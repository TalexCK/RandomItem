package com.alextang.randomtree;

import java.util.List;
import org.bukkit.Material;

record TreeConfig(
        Material rootMaterial,
        Material branchMaterial,
        List<Material> leafMaterials,
        List<Integer> leafProportions,
        double leafDensity,
        int maxBranches,
        Position branchBound
) {
    static TreeConfig defaultTree() {
        return new TreeConfig(
                Material.PALE_OAK_FENCE,
                Material.SPRUCE_FENCE,
                List.of(Material.OAK_LEAVES, Material.JUNGLE_LEAVES,
                        Material.AZALEA_LEAVES, Material.FLOWERING_AZALEA_LEAVES),
                List.of(50, 30, 15, 5),
                0.95,
                5,
                new Position(3, 9, 3)
        );
    }

    static TreeConfig cherryTree() {
        return new TreeConfig(
                Material.PALE_OAK_FENCE,
                Material.DARK_OAK_FENCE,
                List.of(Material.CHERRY_LEAVES),
                List.of(1),
                0.95,
                5,
                new Position(4, 9, 4)
        );
    }

    boolean isBranch(Material material) {
        return material == branchMaterial;
    }

    boolean isLeaf(Material material) {
        return leafMaterials.contains(material);
    }
}
