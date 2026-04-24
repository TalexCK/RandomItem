package com.alextang.randomtree;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;

final class TreeCube {
    static final int DEFAULT_SIZE = 9;

    private final int size;
    private final Material[][][] blocks;

    TreeCube(int size) {
        this.size = size;
        this.blocks = new Material[size][size][size];
    }

    int size() {
        return size;
    }

    int halfSize() {
        return size / 2;
    }

    Material at(Position position) {
        return blocks[position.x() + halfSize()][position.y()][position.z() + halfSize()];
    }

    void set(Position position, Material material) {
        blocks[position.x() + halfSize()][position.y()][position.z() + halfSize()] = material;
    }

    boolean isEmpty(Position position) {
        return at(position) == null;
    }

    List<TreeBlock> blocks() {
        List<TreeBlock> result = new ArrayList<>();
        for (int x = 0; x < size; x++) {
            for (int y = 0; y < size; y++) {
                for (int z = 0; z < size; z++) {
                    Material material = blocks[x][y][z];
                    if (material != null) {
                        result.add(new TreeBlock(
                                new Position(x - halfSize(), y, z - halfSize()),
                                material
                        ));
                    }
                }
            }
        }
        return result;
    }
}
