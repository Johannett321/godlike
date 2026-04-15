package com.godlike.render;

import com.godlike.world.TileType;
import com.godlike.world.WorldMap;
import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Box;

/**
 * Renders dungeon entrances as dark stone archways on DUNGEON tiles.
 * Each entrance is a low-poly structure: a dark pit surround, stone pillars,
 * and a shadowed opening suggesting a cave mouth below ground.
 */
public class DungeonRenderer {

    private final AssetManager assetManager;
    private final Node sceneNode;
    private final TerrainRenderer terrainRenderer;
    private final WorldMap world;

    public DungeonRenderer(AssetManager assetManager, Node sceneNode,
                           TerrainRenderer terrainRenderer, WorldMap world) {
        this.assetManager    = assetManager;
        this.sceneNode       = sceneNode;
        this.terrainRenderer = terrainRenderer;
        this.world           = world;
    }

    /** Scans all DUNGEON tiles and builds their entrance geometry. */
    public void buildAll() {
        int size = world.getSize();
        int half = size / 2;
        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                if (world.getTile(x, z).type == TileType.DUNGEON) {
                    float wx = x - half;
                    float wz = z - half;
                    float wy = terrainRenderer.getHeightAt(wx, wz);
                    attachEntrance(wx, wy, wz);
                }
            }
        }
    }

    private void attachEntrance(float wx, float wy, float wz) {
        Node node = new Node("dungeon_entrance");
        node.setLocalTranslation(wx, wy, wz);

        ColorRGBA darkStone  = new ColorRGBA(0.22f, 0.20f, 0.18f, 1f);
        ColorRGBA pitColor   = new ColorRGBA(0.08f, 0.06f, 0.05f, 1f);
        ColorRGBA stoneMoss  = new ColorRGBA(0.30f, 0.32f, 0.22f, 1f);
        ColorRGBA capstone   = new ColorRGBA(0.35f, 0.33f, 0.28f, 1f);

        // Pit floor — very dark, sunken slab that reads as a dark hole
        Geometry pit = box(0.42f, 0.04f, 0.42f, pitColor, "pit");
        pit.setLocalTranslation(0f, 0.01f, 0f);
        node.attachChild(pit);

        // Stone surround rim — slightly raised ring around the pit
        Geometry rimN = box(0.52f, 0.09f, 0.06f, darkStone, "rimN");
        rimN.setLocalTranslation(0f, 0.09f, -0.48f);
        node.attachChild(rimN);

        Geometry rimS = box(0.52f, 0.09f, 0.06f, darkStone, "rimS");
        rimS.setLocalTranslation(0f, 0.09f, 0.48f);
        node.attachChild(rimS);

        Geometry rimW = box(0.06f, 0.09f, 0.40f, darkStone, "rimW");
        rimW.setLocalTranslation(-0.46f, 0.09f, 0f);
        node.attachChild(rimW);

        Geometry rimE = box(0.06f, 0.09f, 0.40f, darkStone, "rimE");
        rimE.setLocalTranslation(0.46f, 0.09f, 0f);
        node.attachChild(rimE);

        // Two stone pillars flanking the entrance (front side)
        Geometry pillarL = box(0.08f, 0.38f, 0.08f, stoneMoss, "pillarL");
        pillarL.setLocalTranslation(-0.32f, 0.38f, 0.48f);
        node.attachChild(pillarL);

        Geometry pillarR = box(0.08f, 0.38f, 0.08f, stoneMoss, "pillarR");
        pillarR.setLocalTranslation(0.32f, 0.38f, 0.48f);
        node.attachChild(pillarR);

        // Lintel / capstone connecting the pillars
        Geometry lintel = box(0.42f, 0.07f, 0.08f, capstone, "lintel");
        lintel.setLocalTranslation(0f, 0.80f, 0.48f);
        node.attachChild(lintel);

        sceneNode.attachChild(node);
    }

    private Geometry box(float hx, float hy, float hz, ColorRGBA color, String name) {
        Geometry geo = new Geometry(name, new Box(hx, hy, hz));
        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        mat.setColor("Color", color);
        geo.setMaterial(mat);
        return geo;
    }
}
