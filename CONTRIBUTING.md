# Contributing to Godlike

Thanks for taking an interest. This is a hobby project, so the bar is pragmatism over ceremony —
if a change makes the game better and doesn't break the invariants, it's welcome.

## Getting set up

You need **Java 21+** and **Maven**.

```bash
git clone https://github.com/Johannett321/godlike.git
cd godlike
mvn compile exec:exec
```

That's the whole setup. No server, no database, no environment variables, no config files.

To produce a standalone fat jar instead:

```bash
mvn package
java -jar target/godlike-1.0-SNAPSHOT.jar
```

**macOS:** don't pass `-XstartOnFirstThread` yourself. `Main.main()` detects macOS and relaunches the
process with the flag already set.

## Before you start

Read **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)**. It documents the data flow and, more
importantly, the [invariants](docs/ARCHITECTURE.md#invariants) that will silently break the game if
violated — the `129` world size, the `HEIGHT_SCALE` convention, `BuildingType` ordinal stability in
saves, and the rule that shaders must not declare `#version`.

## Conventions

- **`WorldMap` is the single source of truth.** Systems mutate it; renderers only read it. A renderer
  that writes game state is a bug.
- **One renderer per visual concern.** If you're adding a new kind of thing to the world, it gets its
  own renderer class in `render/`.
- **No binary assets.** Every model is built from JME primitives in code, every sound is synthesised
  at runtime with `javax.sound.sampled`, and every shader is hand-written GLSL. Please keep it that
  way — it's the most interesting constraint in the project.
- **Follow the surrounding style.** Section-header comments (`// ── Thing ───…`), aligned enum tables,
  and javadoc on non-obvious classes. Match the file you're editing.
- **Adding a building?** Append to `BuildingType` (never insert — ordinals are persisted in saves),
  add the subclass in `buildings/`, a `BUILD_*` entry in `ToolMode`, geometry in `BuildingRenderer`,
  and a `Job` if it employs someone.

## Testing

There are no automated tests and no linter configured. Verify changes by running the game and
watching the behaviour you touched. If you change something long-running — starvation, reproduction,
tree regrowth, the weather machine — let it run through a few cycles before opening a PR.

Please mention in your PR what you actually observed, and on which OS.

## Pull requests

1. Branch off `main`.
2. Keep the change focused — one concern per PR.
3. Say what you changed, why, and how you verified it.
4. Screenshots or a short clip are very welcome for anything visual.

## Reporting bugs

Open an issue with your OS, Java version (`java -version`), what you did, what you expected, and what
happened instead. For a crash, include the full stack trace — the game prints it to stdout.

## License

By contributing, you agree that your contributions are licensed under the [MIT License](LICENSE).
