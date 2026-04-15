package com.godlike.audio;

import javax.sound.sampled.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Procedural audio: all sounds synthesised at runtime — no audio files needed.
 *
 * Ambient music : slow layered drone (A-pentatonic harmonics with AM modulation)
 * SFX           : terrain brush whoosh, building thud, villager birth jingle
 */
public class SoundManager {

    private static final int   SAMPLE_RATE = 44100;
    private static final float INV_SR      = 1f / SAMPLE_RATE;
    private static final AudioFormat FORMAT =
            new AudioFormat(SAMPLE_RATE, 16, 1, true, false);

    // SFX pool — daemon threads so they don't block JVM shutdown
    private final ExecutorService sfxPool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "godlike-sfx");
        t.setDaemon(true);
        return t;
    });

    // Pre-generated SFX buffers (computed once at startup)
    // Multiple raise/lower variants — randomly selected to avoid repetition
    private static final int BRUSH_VARIANTS = 6;
    private final byte[][] sfxBrushRaise = new byte[BRUSH_VARIANTS][];
    private final byte[][] sfxBrushLower = new byte[BRUSH_VARIANTS][];
    private final byte[] sfxBuildingPlaced;
    private final byte[] sfxVillagerBorn;
    private final byte[] sfxVillagerGrowUp;
    private final byte[] sfxVillagerDied;
    private final byte[] sfxAxeChop;
    private final byte[] sfxChildLaugh;
    private final byte[] sfxHammerStrike;
    private final byte[] sfxDemolish;
    private final byte[] sfxFarming;
    private final byte[] sfxWoodDeposit;
    private final byte[] sfxFootstep;
    private final byte[] sfxThunder;
    private final byte[] sfxPigOink;
    private final byte[] sfxSheepBaa;
    private final byte[] sfxCowMoo;
    private final byte[] sfxChickenCluck;
    private final byte[] sfxBowShot;
    private final byte[] sfxAnimalKilled;
    private final byte[] sfxBellyFlop;
    private final byte[] sfxStoneDeposit;
    private final byte[] sfxBuildingConstructed;

    // Ambient music
    private Thread ambientThread;
    private final AtomicBoolean ambientRunning = new AtomicBoolean(false);

    // Rain ambient loop
    private Thread rainThread;
    private final AtomicBoolean rainRunning = new AtomicBoolean(false);

    // Fire crackle loop
    private Thread fireThread;
    private final AtomicBoolean fireRunning = new AtomicBoolean(false);

    // Brush sound throttle + variant cycling
    private long lastBrushSoundMs = 0;
    private static final long BRUSH_INTERVAL_MS = 140;

    // Footstep throttle — prevents audio-pool flooding when many villagers walk simultaneously
    private long lastFootstepMs = 0;
    private static final long FOOTSTEP_INTERVAL_MS = 160;
    private int lastBrushVariant = -1;
    private final java.util.Random rng = new java.util.Random();

    // Master volume (0-1)
    private float masterVolume = 0.55f;

    public SoundManager() {
        // Raise: sweep through different pitch ranges and durations
        float[] raiseLo  = {60f,  80f,  70f, 100f,  55f,  90f};
        float[] raiseHi  = {200f, 280f, 160f, 340f, 240f, 180f};
        float[] raiseDur = {0.14f,0.20f,0.12f,0.18f,0.22f,0.15f};
        for (int i = 0; i < BRUSH_VARIANTS; i++) {
            final float lo = raiseLo[i], hi = raiseHi[i], dur = raiseDur[i];
            sfxBrushRaise[i] = genBrushSweep(lo, hi, dur, 1f);
        }
        // Lower: sweep downward, varying ranges
        float[] lowerHi  = {280f, 320f, 240f, 360f, 300f, 200f};
        float[] lowerLo  = {60f,  80f,  50f,  90f,  70f,  55f};
        float[] lowerDur = {0.14f,0.20f,0.12f,0.18f,0.22f,0.15f};
        for (int i = 0; i < BRUSH_VARIANTS; i++) {
            final float hi = lowerHi[i], lo = lowerLo[i], dur = lowerDur[i];
            sfxBrushLower[i] = genBrushSweep(hi, lo, dur, 1f);
        }
        sfxBuildingPlaced = genBuildingPlaced();
        sfxVillagerBorn   = genVillagerBorn();
        sfxVillagerGrowUp = genVillagerGrowUp();
        sfxVillagerDied   = genVillagerDied();
        sfxAxeChop        = genAxeChop();
        sfxChildLaugh     = genChildLaugh();
        sfxHammerStrike   = genHammerStrike();
        sfxDemolish       = genDemolish();
        sfxFarming        = genFarming();
        sfxWoodDeposit    = genWoodDeposit();
        sfxFootstep       = genFootstep();
        sfxThunder        = genThunder();
        sfxPigOink        = genPigOink();
        sfxSheepBaa       = genSheepBaa();
        sfxCowMoo         = genCowMoo();
        sfxChickenCluck   = genChickenCluck();
        sfxBowShot        = genBowShot();
        sfxAnimalKilled   = genAnimalKilled();
        sfxBellyFlop      = genBellyFlop();
        sfxStoneDeposit       = genStoneDeposit();
        sfxBuildingConstructed = genBuildingConstructed();
    }

    // ── Public API ────────────────────────────────────────────────────────────

    public void startAmbient() {
        if (ambientRunning.getAndSet(true)) return;
        ambientThread = new Thread(this::ambientLoop, "godlike-ambient");
        ambientThread.setDaemon(true);
        ambientThread.start();
    }

    public void stopAmbient() {
        ambientRunning.set(false);
        if (ambientThread != null) ambientThread.interrupt();
    }

    /** Called every frame while terrain brush is active; internally throttled. */
    public void onTerrainRaise() {
        long now = System.currentTimeMillis();
        if (now - lastBrushSoundMs > BRUSH_INTERVAL_MS) {
            lastBrushSoundMs = now;
            playSfx(sfxBrushRaise[pickVariant()], 0.32f);
        }
    }

    public void onTerrainLower() {
        long now = System.currentTimeMillis();
        if (now - lastBrushSoundMs > BRUSH_INTERVAL_MS) {
            lastBrushSoundMs = now;
            playSfx(sfxBrushLower[pickVariant()], 0.32f);
        }
    }

    public void onBuildingPlaced()   { playSfx(sfxBuildingPlaced, 0.7f); }
    public void onVillagerBorn()     { playSfx(sfxVillagerBorn,   0.6f); }
    public void onVillagerGrowUp()   { playSfx(sfxVillagerGrowUp, 0.5f); }
    public void onVillagerDied()     { playSfx(sfxVillagerDied,   0.8f); }
    public void onAxeChop()          { playSfx(sfxAxeChop,        0.6f); }
    public void onChildLaugh()       { playSfx(sfxChildLaugh,     0.45f); }
    public void onHammerStrike()     { playSfx(sfxHammerStrike,   0.55f); }
    public void onDemolish()         { playSfx(sfxDemolish,       0.75f); }
    public void onFarming()          { playSfx(sfxFarming,         0.40f); }
    public void onWoodDeposit()      { playSfx(sfxWoodDeposit,     0.60f); }
    public void onThunder()          { playSfx(sfxThunder,          0.90f); }
    public void onPigSound()         { playSfx(sfxPigOink,          0.55f); }
    public void onSheepSound()       { playSfx(sfxSheepBaa,         0.55f); }
    public void onCowSound()         { playSfx(sfxCowMoo,           0.60f); }
    public void onChickenSound()     { playSfx(sfxChickenCluck,     0.45f); }
    public void onBowShot()          { playSfx(sfxBowShot,          0.65f); }
    public void onAnimalKilled()     { playSfx(sfxAnimalKilled,     0.70f); }
    public void onBellyFlop()        { playSfx(sfxBellyFlop,        0.60f); }
    public void onStoneDeposit()         { playSfx(sfxStoneDeposit,         0.65f); }
    public void onBuildingConstructed()  { playSfx(sfxBuildingConstructed,  0.80f); }
    public void onFootstep() {
        long now = System.currentTimeMillis();
        if (now - lastFootstepMs < FOOTSTEP_INTERVAL_MS) return;
        lastFootstepMs = now;
        playSfx(sfxFootstep, 0.65f);
    }

    /** Start looping soft rain sound. Safe to call repeatedly. */
    public void startRain() {
        if (rainRunning.getAndSet(true)) return;
        rainThread = new Thread(this::rainLoop, "godlike-rain");
        rainThread.setDaemon(true);
        rainThread.start();
    }

    /** Stop the rain sound loop. */
    public void stopRain() {
        rainRunning.set(false);
        if (rainThread != null) rainThread.interrupt();
    }

    /** Start looping fireplace crackle. Safe to call when already running. */
    public void startFireCrackle() {
        if (fireRunning.getAndSet(true)) return;
        fireThread = new Thread(this::fireLoop, "godlike-fire");
        fireThread.setDaemon(true);
        fireThread.start();
    }

    /** Stop the fire crackle loop. */
    public void stopFireCrackle() {
        fireRunning.set(false);
        if (fireThread != null) fireThread.interrupt();
    }

    public void setMasterVolume(float v) { masterVolume = Math.max(0, Math.min(1, v)); }

    public void shutdown() {
        stopAmbient();
        stopRain();
        stopFireCrackle();
        sfxPool.shutdownNow();
    }

    // ── Rain loop ─────────────────────────────────────────────────────────────

    /**
     * ASMR rain: sparse noise-burst taps with very fast exponential decay.
     *
     * Real water drops are broadband noise impulses — NOT pitched sine waves.
     * Each drop: white noise * envelope that decays in 8–22 ms.
     * A gentle single-pole low-pass softens sharp edges.
     * Drop rate: ~20–50/sec (sparse and calm, not a wall of sound).
     * Fades in smoothly over 5 seconds.
     */
    private void rainLoop() {
        try {
            SourceDataLine line = openLine();
            line.start();

            int chunkSamples = 512;
            byte[] buf = new byte[chunkSamples * 2];

            // Up to 6 simultaneously decaying drop impulses
            int MAX_DROPS = 6;
            double[] dropEnv   = new double[MAX_DROPS]; // current amplitude (0 = silent)
            double[] dropDecay = new double[MAX_DROPS]; // per-sample multiplier

            long   sampleIndex   = 0;
            double nextDropSample = 0.0;

            // Fade-in over 5 s
            double fadeInSamples = 5.0 * SAMPLE_RATE;

            // Single-pole low-pass for softness (coefficient = 0.55 → ~8 kHz cutoff)
            float lpState = 0f;
            final float LP = 0.55f;

            while (rainRunning.get() && !Thread.currentThread().isInterrupted()) {
                for (int i = 0; i < chunkSamples; i++) {

                    // Smooth ease-in² fade
                    double fadeIn = Math.min(1.0, sampleIndex / fadeInSamples);
                    fadeIn = fadeIn * fadeIn;

                    // Spawn a new drop impulse?
                    if (sampleIndex >= (long) nextDropSample) {
                        for (int d = 0; d < MAX_DROPS; d++) {
                            if (dropEnv[d] < 0.001) {
                                // Varied peak amplitude — quieter drops feel more natural
                                dropEnv[d] = 0.30 + rng.nextDouble() * 0.55;
                                // Decay: 8–22 ms (very short — water tap, not reverb)
                                double decayMs = 8.0 + rng.nextDouble() * 14.0;
                                double halfLife = decayMs * SAMPLE_RATE / 1000.0;
                                dropDecay[d] = Math.pow(0.5, 1.0 / halfLife);
                                break;
                            }
                        }
                        // Next drop: 22–65 ms gap → ~20–45 drops/sec, calm pace
                        double gapMs = 22.0 + rng.nextDouble() * 43.0;
                        nextDropSample = sampleIndex + gapMs * SAMPLE_RATE / 1000.0;
                    }

                    // Sum active drops — each drop is noise * envelope
                    double raw = 0.0;
                    for (int d = 0; d < MAX_DROPS; d++) {
                        if (dropEnv[d] > 0.001) {
                            raw += (rng.nextFloat() * 2f - 1f) * dropEnv[d];
                            dropEnv[d] *= dropDecay[d];
                        } else {
                            dropEnv[d] = 0.0;
                        }
                    }

                    // Extremely quiet continuous drizzle hiss underneath
                    raw += (rng.nextFloat() * 2f - 1f) * 0.006f;

                    // Single-pole low-pass — rounds off the click, makes it sound soft
                    lpState = lpState * (1f - LP) + (float) raw * LP;

                    // Final gain: quiet, smooth, soothing
                    double out = lpState * masterVolume * 0.11 * fadeIn;
                    out = Math.max(-1.0, Math.min(1.0, out));

                    short s = (short)(out * Short.MAX_VALUE);
                    buf[i * 2]     = (byte)(s & 0xFF);
                    buf[i * 2 + 1] = (byte)((s >> 8) & 0xFF);
                    sampleIndex++;
                }
                line.write(buf, 0, buf.length);
            }
            line.drain();
            line.close();
        } catch (Exception e) {
            // Thread interrupted — expected on stopRain()
        }
    }

    // ── Fire crackle loop ─────────────────────────────────────────────────────

    /**
     * Procedural fire crackle: continuous warm noise base with random wood pops.
     * Layer 1 — brown noise (integrated white + LPF): persistent crackle base.
     * Layer 2 — random pop impulses: individual log snaps, ~2 pops/sec.
     * Layer 3 — mid-freq hiss: hissing sap/air.
     * Fades in over ~3 s so starting a fireplace feels gradual.
     */
    private void fireLoop() {
        try {
            SourceDataLine line = openLine();
            line.start();

            int chunkSamples = 512;
            byte[] buf = new byte[chunkSamples * 2];

            double brownie   = 0.0;
            double lpCrackle = 0.0;
            double lpHiss    = 0.0;
            double fadeIn    = 0.0;
            double FADE_RATE = 1.0 / (SAMPLE_RATE * 3.0); // 3-second fade in

            int    MAX_POPS  = 5;
            double[] popAmp   = new double[MAX_POPS];
            double[] popDecay = new double[MAX_POPS];

            java.util.Random fr = new java.util.Random(42);

            while (fireRunning.get()) {
                for (int i = 0; i < chunkSamples; i++) {
                    fadeIn = Math.min(1.0, fadeIn + FADE_RATE);

                    double white = fr.nextGaussian();
                    brownie   = brownie   * 0.998 + white * 0.002;
                    lpCrackle = lpCrackle * 0.960 + brownie * 0.040;
                    lpHiss    = lpHiss    * 0.600 + white   * 0.400;

                    if (fr.nextDouble() < 0.0025) { // ~2 pops/sec average
                        int slot = fr.nextInt(MAX_POPS);
                        popAmp[slot]   = 0.6 + fr.nextDouble() * 0.8;
                        popDecay[slot] = 0.9990 - fr.nextDouble() * 0.0006;
                    }
                    double popSum = 0;
                    for (int p = 0; p < MAX_POPS; p++) {
                        if (popAmp[p] > 0.005) {
                            popSum += popAmp[p] * fr.nextGaussian() * 0.35;
                            popAmp[p] *= popDecay[p];
                        }
                    }

                    double sample = lpCrackle * 2.8 + lpHiss * 0.18 + popSum;
                    sample = Math.tanh(sample * 0.55) * 0.38 * fadeIn * masterVolume;
                    sample = Math.max(-1.0, Math.min(1.0, sample));

                    short s = (short)(sample * Short.MAX_VALUE);
                    buf[i * 2]     = (byte)(s & 0xFF);
                    buf[i * 2 + 1] = (byte)((s >> 8) & 0xFF);
                }
                line.write(buf, 0, buf.length);
            }
            line.drain();
            line.close();
        } catch (Exception ignored) {
            // Thread interrupted — expected on stopFireCrackle()
        }
    }

    // ── Ambient music loop ────────────────────────────────────────────────────

    /**
     * Generative ambient: 5 sine oscillators tuned to A-pentatonic
     * (A2 110, E3 165, A3 220, C#4 277, E4 330 Hz).
     * Each oscillator's amplitude is slowly modulated by a unique LFO so the
     * sound breathes and shifts without repeating mechanically.
     */
    private void ambientLoop() {
        try {
            SourceDataLine line = openLine();
            line.start();

            double[] freqs  = {110.0, 165.0, 220.0, 277.0, 330.0, 440.0};
            double[] lfoHz  = {0.07,  0.11,  0.09,  0.13,  0.08,  0.06};
            double[] lfoOff = {0.0,   1.2,   2.4,   0.7,   1.8,   3.1};
            double[] gains  = {0.28,  0.22,  0.18,  0.14,  0.16,  0.10};

            // Phase accumulators
            double[] phase  = new double[freqs.length];
            double   t      = 0.0;

            int chunkSamples = 512;
            byte[] buf = new byte[chunkSamples * 2];

            while (ambientRunning.get() && !Thread.currentThread().isInterrupted()) {
                for (int i = 0; i < chunkSamples; i++) {
                    double sample = 0;
                    for (int o = 0; o < freqs.length; o++) {
                        // Slow AM envelope per oscillator
                        double lfo    = 0.5 + 0.5 * Math.sin(2 * Math.PI * lfoHz[o] * t + lfoOff[o]);
                        double amp    = gains[o] * lfo;
                        sample       += amp * Math.sin(phase[o]);
                        phase[o]     += 2 * Math.PI * freqs[o] * INV_SR;
                        if (phase[o] > 2 * Math.PI) phase[o] -= 2 * Math.PI;
                    }
                    t += INV_SR;

                    // Soft clip + master volume
                    sample = Math.tanh(sample) * masterVolume * 0.6;
                    short s = (short)(sample * Short.MAX_VALUE);
                    buf[i * 2]     = (byte)(s & 0xFF);
                    buf[i * 2 + 1] = (byte)((s >> 8) & 0xFF);
                }
                line.write(buf, 0, buf.length);
            }
            line.drain();
            line.close();
        } catch (Exception e) {
            // Thread interrupted on shutdown — expected
        }
    }

    // ── SFX synthesis ─────────────────────────────────────────────────────────

    /**
     * Pitch sweep with earth-noise texture.
     * @param freqStart  starting frequency Hz
     * @param freqEnd    ending frequency Hz
     * @param dur        duration in seconds
     * @param sign       unused, kept for signature clarity
     */
    private byte[] genBrushSweep(float freqStart, float freqEnd, float dur, float sign) {
        // Add slight random detune per variant to break sameness even further
        float detune = 0.88f + rng.nextFloat() * 0.24f; // 0.88–1.12×
        float lo = freqStart * detune, hi = freqEnd * detune;
        float noiseMix = 0.20f + rng.nextFloat() * 0.20f; // 0.20–0.40

        return synthesize(dur, (i, n) -> {
            float t     = (float) i / n;
            // Instantaneous frequency: linear sweep
            float freq  = lo + (hi - lo) * t;
            // Phase via integration: phase += 2π·freq·dt each sample
            float phase = (float)(2 * Math.PI * (lo * t + (hi - lo) * t * t * 0.5f) * dur);
            float tone  = (float) Math.sin(phase);
            // Soft noise layer for earthy texture
            float noise = (float)(rng.nextGaussian() * 0.4);
            // Bell envelope: rises and falls
            float env   = (float) Math.sin(Math.PI * t);
            return (tone * (1f - noiseMix) + noise * noiseMix) * env * 0.55f;
        });
    }

    /** Woody thud + short resonant ring — building placed. */
    private byte[] genBuildingPlaced() {
        float dur = 0.45f;
        return synthesize(dur, (i, n) -> {
            float t   = (float) i / n;
            // Low thud
            float thud = (float) Math.sin(2 * Math.PI * 90f * t) *
                         (float) Math.exp(-t * 18f);
            // Mid resonance
            float ring = (float) Math.sin(2 * Math.PI * 520f * t) *
                         (float) Math.exp(-t * 9f) * 0.4f;
            // High tap
            float tap  = (float) Math.sin(2 * Math.PI * 1200f * t) *
                         (float) Math.exp(-t * 40f) * 0.2f;
            return thud + ring + tap;
        });
    }

    /**
     * Ascending pentatonic arpeggio — villager born.
     * Notes: A4 440, C#5 554, E5 659, A5 880 (16th notes at ~120 BPM)
     */
    private byte[] genVillagerBorn() {
        float noteDur  = 0.12f;
        float[] notes  = {440f, 554f, 659f, 880f};
        float totalDur = noteDur * notes.length + 0.15f;
        int   total    = (int)(SAMPLE_RATE * totalDur);
        byte[] buf     = new byte[total * 2];

        for (int ni = 0; ni < notes.length; ni++) {
            int start = (int)(SAMPLE_RATE * ni * noteDur);
            int len   = (int)(SAMPLE_RATE * noteDur);
            for (int s = 0; s < len && (start + s) < total; s++) {
                float t   = (float) s / (SAMPLE_RATE * noteDur);
                float env = (float) Math.exp(-t * 6f) * (float) Math.sin(Math.PI * t);
                float v   = (float) Math.sin(2 * Math.PI * notes[ni] * s * INV_SR) * env * 0.6f;
                // Overtone for brightness
                v += (float) Math.sin(2 * Math.PI * notes[ni] * 2f * s * INV_SR) * env * 0.15f;
                int idx = (start + s) * 2;
                accumulateSample(buf, idx, v);
            }
        }
        return buf;
    }

    /** Gentle rising two-note chime — child grows up. */
    private byte[] genVillagerGrowUp() {
        float dur = 0.5f;
        return synthesize(dur, (i, n) -> {
            float t  = (float) i / n;
            float f1 = (float) Math.sin(2 * Math.PI * 523f * i * INV_SR); // C5
            float f2 = (t > 0.25f)
                    ? (float) Math.sin(2 * Math.PI * 784f * (i - n * 0.25f) * INV_SR) // G5
                    : 0f;
            float env = (float) Math.exp(-t * 5f);
            return (f1 * (t < 0.35f ? 1 : 0) + f2) * env * 0.5f;
        });
    }

    /**
     * Child giggle: two quick high-pitched "hee" bursts (650 Hz and 820 Hz).
     */
    private byte[] genChildLaugh() {
        float totalDur = 0.55f;
        int total = (int)(SAMPLE_RATE * totalDur);
        byte[] buf = new byte[total * 2];

        // First burst: 650 Hz for 0.15s
        int len1 = (int)(SAMPLE_RATE * 0.15f);
        for (int s = 0; s < len1 && s < total; s++) {
            float t   = (float) s / len1;
            float env = (float)(Math.sin(Math.PI * t) * Math.exp(-t * 4f));
            float v   = (float) Math.sin(2 * Math.PI * 650f * s * INV_SR) * env * 0.55f;
            v += (float) Math.sin(2 * Math.PI * 1300f * s * INV_SR) * env * 0.12f;
            accumulateSample(buf, s * 2, v);
        }
        // Second burst: 820 Hz starting at 0.22s
        int start2 = (int)(SAMPLE_RATE * 0.22f);
        int len2   = (int)(SAMPLE_RATE * 0.18f);
        for (int s = 0; s < len2 && (start2 + s) < total; s++) {
            float t   = (float) s / len2;
            float env = (float)(Math.sin(Math.PI * t) * Math.exp(-t * 4.5f));
            float v   = (float) Math.sin(2 * Math.PI * 820f * s * INV_SR) * env * 0.50f;
            v += (float) Math.sin(2 * Math.PI * 1640f * s * INV_SR) * env * 0.10f;
            accumulateSample(buf, (start2 + s) * 2, v);
        }
        return buf;
    }

    /**
     * Sharp woody axe thud — carpenter chopping a tree.
     * Short transient: impact crack + brief resonance.
     */
    private byte[] genAxeChop() {
        float dur = 0.18f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            // Hard impact click (very fast attack, sharp decay)
            float crack = (float) Math.sin(2 * Math.PI * 320f * i * INV_SR)
                          * (float) Math.exp(-t * 60f);
            // Woody body resonance
            float wood  = (float) Math.sin(2 * Math.PI * 140f * i * INV_SR)
                          * (float) Math.exp(-t * 25f) * 0.6f;
            // Noise burst for roughness
            float noise = (float)(rng.nextGaussian() * 0.3) * (float) Math.exp(-t * 40f);
            return (crack + wood + noise) * 0.8f;
        });
    }

    /**
     * Mournful descending toll — villager died from starvation.
     * Low minor third (A2–C3) with a slow decay and distortion grit.
     */
    private byte[] genVillagerDied() {
        float dur = 1.2f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            // Descending from 220 Hz (A3) to 110 Hz (A2) over the duration
            float freq = 220f * (float) Math.pow(0.5f, t);
            float tone = (float) Math.sin(2 * Math.PI * freq * i * INV_SR);
            // Minor third overtone at 5/4 of base (slightly flat for tension)
            float minor = (float) Math.sin(2 * Math.PI * freq * 1.19f * i * INV_SR) * 0.35f;
            // Slow exponential decay with slight initial swell
            float env = (float) Math.exp(-t * 3.5f) * Math.min(1f, t * 12f);
            // Subtle grit / noise
            float grit = (float)(rng.nextGaussian() * 0.08);
            return (float) Math.tanh((tone + minor + grit) * env * 0.75f);
        });
    }

    /**
     * Whisper-quiet footfall on earth — villager walking.
     * Very short (55 ms): soft low thud + faint soil crunch, almost subliminal.
     */
    private byte[] genFootstep() {
        float dur = 0.075f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            // Percussive low thud: uses cosine so it starts at full amplitude (no zero-start delay)
            float thud   = (float) Math.cos(2 * Math.PI * 65f * i * INV_SR)
                           * (float) Math.exp(-t * 28f) * 0.75f;
            // Soil crunch texture: bandpass-ish noise envelope
            float crunch = (float)(rng.nextGaussian() * 0.30) * (float) Math.exp(-t * 40f);
            // Subtle high-freq click at impact (t≈0)
            float click  = (float)(rng.nextGaussian() * 0.15) * (float) Math.exp(-t * 120f);
            return (thud + crunch + click) * 0.70f;
        });
    }

    /**
     * Soft earthy hoe-strike — farmer tending crops.
     * Dull thud of metal meeting soil: low body + gritty noise layer, ~0.18 s.
     */
    /**
     * Thunder boom: sharp crack (lightning ionisation) → deep low-frequency rumble
     * that reverberates and slowly fades over ~2.5 seconds.
     */
    private byte[] genThunder() {
        float dur = 2.5f;
        float[] lpState = {0f};
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            // Initial sharp crack (first 60 ms)
            float crack = (t < 0.025f)
                ? (float)(rng.nextGaussian() * 0.9) * (float) Math.exp(-t * 80f)
                : 0f;
            // Deep rumble: multiple low-frequency components with long decay
            float rumble = (float)(rng.nextGaussian() * 0.55) * (float) Math.exp(-t * 2.2f);
            // Low-pass the rumble so it sounds deep (simple IIR)
            lpState[0] = lpState[0] * 0.96f + rumble * 0.04f;
            // Subtle pitch warble for natural feel
            float warble = (float) Math.sin(2 * Math.PI * 38f * i * INV_SR)
                           * (float) Math.exp(-t * 3.5f) * 0.25f;
            return (crack + lpState[0] + warble) * 0.80f;
        });
    }

    private byte[] genFarming() {
        float dur = 0.18f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            // Soft earthy thud — lower and duller than the axe
            float thud = (float) Math.sin(2 * Math.PI * 95f * i * INV_SR)
                         * (float) Math.exp(-t * 22f) * 0.65f;
            // Gritty soil texture
            float grit = (float)(rng.nextGaussian() * 0.3) * (float) Math.exp(-t * 35f);
            // Faint scrape tail
            float scrape = (float)(rng.nextGaussian() * 0.12) * (float) Math.exp(-t * 9f);
            return (float) Math.tanh((thud + grit + scrape) * 0.75f);
        });
    }

    /**
     * Woody clunk of logs landing on a pile — carpenter depositing wood.
     * Short overlapping woody tones that decay quickly, ~0.25 s.
     */
    private byte[] genWoodDeposit() {
        float dur = 0.25f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            // Primary log impact
            float log1 = (float) Math.sin(2 * Math.PI * 130f * i * INV_SR)
                         * (float) Math.exp(-t * 18f) * 0.65f;
            // Second log rattle (slightly higher pitch, delayed)
            float log2 = (i > 800)
                ? (float) Math.sin(2 * Math.PI * 175f * (i - 800) * INV_SR)
                  * (float) Math.exp(-(t - 800f * INV_SR) * 22f) * 0.40f
                : 0f;
            // Woody knock transient
            float knock = (float) Math.sin(2 * Math.PI * 380f * i * INV_SR)
                          * (float) Math.exp(-t * 45f) * 0.25f;
            return (float) Math.tanh((log1 + log2 + knock) * 0.80f);
        });
    }

    /**
     * Heavy clack of stone chunks dropped at the stonecutter's hut.
     * Short sharp transient with a gravel-scatter tail, ~0.22 s.
     */
    private byte[] genStoneDeposit() {
        float dur = 0.22f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            // Hard stone impact — lower fundamental, sharper decay than wood
            float impact = (float) Math.sin(2 * Math.PI * 90f * i * INV_SR)
                           * (float) Math.exp(-t * 28f) * 0.70f;
            // High-frequency click transient
            float click = (float) Math.sin(2 * Math.PI * 620f * i * INV_SR)
                          * (float) Math.exp(-t * 60f) * 0.35f;
            // Gravel scatter noise tail
            float gravel = (float)(rng.nextGaussian() * 0.18) * (float) Math.exp(-t * 20f);
            return (float) Math.tanh((impact + click + gravel) * 0.85f);
        });
    }

    /**
     * Triumphant two-note chime — building construction complete.
     * A bright bell strike (E5) followed by a higher octave (E6) with warm overtones, ~0.9 s.
     */
    private byte[] genBuildingConstructed() {
        float noteDur = 0.38f;
        float[] freqs = {659f, 1319f}; // E5 then E6
        float totalDur = noteDur + 0.55f;
        int total = (int)(SAMPLE_RATE * totalDur);
        byte[] buf = new byte[total * 2];

        for (int ni = 0; ni < freqs.length; ni++) {
            int startSample = (int)(SAMPLE_RATE * ni * 0.28f);
            int len = (int)(SAMPLE_RATE * noteDur);
            for (int s = 0; s < len && (startSample + s) < total; s++) {
                float t   = (float) s / (SAMPLE_RATE * noteDur);
                float env = (float) Math.exp(-t * 5.5f);
                float v   = (float) Math.sin(2 * Math.PI * freqs[ni] * s * INV_SR) * env * 0.55f;
                // Second harmonic for bell-like brightness
                v += (float) Math.sin(2 * Math.PI * freqs[ni] * 2f * s * INV_SR) * env * 0.18f;
                // Soft noise attack transient
                if (s < 400) v += (float)(rng.nextGaussian() * 0.15) * (1f - s / 400f);

                int idx = (startSample + s) * 2;
                int cur = ((buf[idx] & 0xFF) | ((buf[idx + 1] & 0xFF) << 8));
                if (cur > 32767) cur -= 65536;
                int sample = (int)(v * 32000f);
                int mixed  = Math.max(-32768, Math.min(32767, cur + sample));
                buf[idx]     = (byte)(mixed & 0xFF);
                buf[idx + 1] = (byte)((mixed >> 8) & 0xFF);
            }
        }
        return buf;
    }

    /**
     * Percussive hammer thud — wood being nailed/hammered at a construction site.
     * Hard transient click + low resonant thump, ~0.14 s total.
     */
    private byte[] genHammerStrike() {
        float dur = 0.14f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            // Hard transient click at t=0
            float click = (float)(rng.nextGaussian() * 0.6) * (float) Math.exp(-t * 350f);
            // Low wooden thud body
            float thud = (float) Math.sin(2 * Math.PI * 160f * i * INV_SR)
                         * (float) Math.exp(-t * 30f) * 0.7f;
            // Short mid-range knock
            float knock = (float) Math.sin(2 * Math.PI * 420f * i * INV_SR)
                          * (float) Math.exp(-t * 60f) * 0.3f;
            return (float) Math.tanh((click + thud + knock) * 0.9f);
        });
    }

    /**
     * Demolish crash: rumbling debris fall + crack.
     * ~0.6 s decaying noise burst with low thud.
     */
    private byte[] genDemolish() {
        float dur = 0.6f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            // Falling debris: decaying noise
            float noise = (float)(rng.nextGaussian() * 0.6) * (float) Math.exp(-t * 7f);
            // Initial crack impact
            float crack = (float) Math.sin(2 * Math.PI * 200f * i * INV_SR)
                          * (float) Math.exp(-t * 20f) * 0.5f;
            // Low rumble
            float rumble = (float) Math.sin(2 * Math.PI * 60f * i * INV_SR)
                           * (float) Math.exp(-t * 5f) * 0.4f;
            return (float) Math.tanh((noise + crack + rumble) * 0.85f);
        });
    }

    /** Picks a random variant index, never repeating the last one. */
    private int pickVariant() {
        int v;
        do { v = rng.nextInt(BRUSH_VARIANTS); } while (v == lastBrushVariant);
        lastBrushVariant = v;
        return v;
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    @FunctionalInterface
    interface SynthFn { float sample(int i, int n); }

    private byte[] synthesize(float durationSec, SynthFn fn) {
        int n   = (int)(SAMPLE_RATE * durationSec);
        byte[] buf = new byte[n * 2];
        for (int i = 0; i < n; i++) {
            float v = Math.max(-1f, Math.min(1f, fn.sample(i, n)));
            short s = (short)(v * Short.MAX_VALUE);
            buf[i * 2]     = (byte)(s & 0xFF);
            buf[i * 2 + 1] = (byte)((s >> 8) & 0xFF);
        }
        return buf;
    }

    /** Mix a sample value into an existing buffer (for arpeggio building). */
    private void accumulateSample(byte[] buf, int idx, float v) {
        if (idx + 1 >= buf.length) return;
        short existing = (short)((buf[idx + 1] << 8) | (buf[idx] & 0xFF));
        float mixed = Math.max(-1f, Math.min(1f, existing / (float)Short.MAX_VALUE + v));
        short s = (short)(mixed * Short.MAX_VALUE);
        buf[idx]     = (byte)(s & 0xFF);
        buf[idx + 1] = (byte)((s >> 8) & 0xFF);
    }

    private void playSfx(byte[] pcm, float volume) {
        sfxPool.submit(() -> {
            try {
                SourceDataLine line = openLine();
                line.start();
                // Apply master volume + per-sfx volume
                float vol = masterVolume * volume;
                byte[] scaled = new byte[pcm.length];
                for (int i = 0; i < pcm.length - 1; i += 2) {
                    short s = (short)((pcm[i + 1] << 8) | (pcm[i] & 0xFF));
                    short out = (short)(s * vol);
                    scaled[i]     = (byte)(out & 0xFF);
                    scaled[i + 1] = (byte)((out >> 8) & 0xFF);
                }
                line.write(scaled, 0, scaled.length);
                line.drain();
                line.close();
            } catch (Exception ignored) {}
        });
    }

    private SourceDataLine openLine() throws LineUnavailableException {
        SourceDataLine line = AudioSystem.getSourceDataLine(FORMAT);
        line.open(FORMAT, SAMPLE_RATE / 4); // small buffer for low latency
        return line;
    }

    // ── Animal & hunter sounds ────────────────────────────────────────────────

    /** Pig oink: nasal mid-frequency grunt with quick decay. */
    private byte[] genPigOink() {
        float dur = 0.28f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            float env = (float) Math.exp(-t * 12f);
            // Nasal formant around 350 Hz + 700 Hz
            float base = (float) Math.sin(2 * Math.PI * 350f * i * INV_SR);
            float harm = (float) Math.sin(2 * Math.PI * 700f * i * INV_SR) * 0.4f;
            // Quick frequency drop for "oink" character
            float drop = (float) Math.sin(2 * Math.PI * (400f - t * 200f) * i * INV_SR) * 0.3f;
            return (base + harm + drop) * env * 0.7f;
        });
    }

    /** Sheep baa: warm tremolo bleat. */
    private byte[] genSheepBaa() {
        float dur = 0.55f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            float env = (float)(Math.exp(-t * 3f) * (0.4f + 0.6f * Math.exp(-t * 8f)));
            // Tremolo: AM modulation at 8 Hz
            float trem = 0.7f + 0.3f * (float) Math.sin(2 * Math.PI * 8f * t);
            float base = (float) Math.sin(2 * Math.PI * 280f * i * INV_SR);
            float harm = (float) Math.sin(2 * Math.PI * 560f * i * INV_SR) * 0.3f;
            return (base + harm) * env * trem * 0.65f;
        });
    }

    /** Cow moo: deep low pitch with long sustain. */
    private byte[] genCowMoo() {
        float dur = 0.80f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            float env = (float)(t < 0.1f ? t / 0.1f : Math.exp(-(t - 0.1f) * 3.5f));
            // Deep 120 Hz with rich harmonics
            float base = (float) Math.sin(2 * Math.PI * 120f * i * INV_SR);
            float h2   = (float) Math.sin(2 * Math.PI * 240f * i * INV_SR) * 0.5f;
            float h3   = (float) Math.sin(2 * Math.PI * 360f * i * INV_SR) * 0.25f;
            return (float) Math.tanh((base + h2 + h3) * env * 0.8f);
        });
    }

    /** Chicken cluck: short percussive click with rising chirp. */
    private byte[] genChickenCluck() {
        float dur = 0.18f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            float env = (float) Math.exp(-t * 22f);
            // Click transient + short chirp
            float click = (float)(rng.nextGaussian() * 0.4) * (float) Math.exp(-t * 200f);
            float chirp = (float) Math.sin(2 * Math.PI * (600f + t * 800f) * i * INV_SR) * 0.5f;
            return (click + chirp) * env * 0.75f;
        });
    }

    /** Bow shot: short sharp whistle/whoosh. */
    private byte[] genBowShot() {
        float dur = 0.22f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            float env = (float) Math.exp(-t * 18f);
            // High-frequency whoosh: noise shaped with falling freq
            float noise = (float)(rng.nextGaussian() * 0.5);
            float pitch = (float) Math.sin(2 * Math.PI * (1200f - t * 600f) * i * INV_SR) * 0.3f;
            return (noise + pitch) * env * 0.5f;
        });
    }

    /** Animal killed: short yelp/thump. */
    private byte[] genAnimalKilled() {
        float dur = 0.35f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            float env = (float) Math.exp(-t * 10f);
            // Low thump
            float thump = (float) Math.sin(2 * Math.PI * 180f * i * INV_SR)
                          * (float) Math.exp(-t * 15f);
            // Brief yelp
            float yelp = (float) Math.sin(2 * Math.PI * (600f - t * 400f) * i * INV_SR)
                         * (float) Math.exp(-t * 20f) * 0.4f;
            return (float) Math.tanh((thump + yelp) * env * 0.9f);
        });
    }

    /** Belly flop: comedic heavy thud. */
    private byte[] genBellyFlop() {
        float dur = 0.40f;
        return synthesize(dur, (i, n) -> {
            float t = (float) i / n;
            // Impact at t=0: heavy thump
            float thump = (float) Math.sin(2 * Math.PI * 90f * i * INV_SR)
                          * (float) Math.exp(-t * 12f);
            // Resonant body slap
            float slap  = (float)(rng.nextGaussian() * 0.3) * (float) Math.exp(-t * 25f);
            // Comedic mid squeak
            float squeak = (float) Math.sin(2 * Math.PI * (800f - t * 500f) * i * INV_SR)
                           * (float) Math.exp(-t * 30f) * 0.2f;
            return (float) Math.tanh((thump + slap + squeak) * 0.85f);
        });
    }
}
