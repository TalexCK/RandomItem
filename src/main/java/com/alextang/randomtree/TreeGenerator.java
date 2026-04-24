package com.alextang.randomtree;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Material;

final class TreeGenerator {
    private static final Position[] DIRECTIONS = {
            new Position(1, 0, 0),
            new Position(-1, 0, 0),
            new Position(0, 1, 0),
            new Position(0, -1, 0),
            new Position(0, 0, 1),
            new Position(0, 0, -1)
    };

    private static final Position[] HORIZONTAL_DIRECTIONS = {
            new Position(1, 0, 0),
            new Position(0, 0, 1),
            new Position(-1, 0, 0),
            new Position(0, 0, -1)
    };

    TreeCube generate(TreeConfig config, int size) {
        TreeCube tree = new TreeCube(size);
        List<Position> leafPositions = new ArrayList<>();

        tree.set(new Position(0, 0, 0), config.rootMaterial());
        wander(config, tree, new Position(0, 1, 0), leafPositions,
                0.9, Direction.POSITIVE_Y, randomInt(tree.size() / 2, tree.size()));

        int branchCount = 0;
        for (int y = 1; y < tree.size(); y++) {
            if (branchCount > config.maxBranches()) {
                break;
            }

            double probability = Math.max(0.0, -0.05 * (y - 1) * (y - 9));
            if (randomDouble() < probability) {
                for (int x = -tree.halfSize(); x <= tree.halfSize(); x++) {
                    for (int z = -tree.halfSize(); z <= tree.halfSize(); z++) {
                        Position branchPosition = new Position(x, y, z);
                        if (tree.at(branchPosition) == config.branchMaterial()) {
                            RandomDirection direction = randomDirection();
                            int depth = Math.max(1, (int) (tree.size() * 0.7 - y * 3 / 2.0));
                            wander(config, tree, branchPosition.delta(direction.offset()),
                                    leafPositions, 0.1, direction.direction(), depth);
                        }
                    }
                }
                branchCount++;
            }
        }

        placeLeaves(config, tree, leafPositions);
        return tree;
    }

    private void wander(TreeConfig config, TreeCube tree, Position start,
                        List<Position> leafPositions, double verticalProbability,
                        Direction initialDirection, int depth) {
        Position position = start;
        Direction lastDirection = initialDirection;

        while (depth > 0) {
            if (!inBound(tree, position)) {
                break;
            }
            if (Math.abs(position.x()) > config.branchBound().x()
                    || Math.abs(position.z()) > config.branchBound().z()
                    || position.y() > config.branchBound().y()) {
                break;
            }
            if (isPlacingValid(config, tree, config.branchMaterial(), position, lastDirection)) {
                tree.set(position, config.branchMaterial());
            } else {
                break;
            }

            double probability = randomDouble();
            int axis = randomInt(0, 3);
            if (probability < verticalProbability && position.y() <= tree.size() - 2) {
                position = position.delta(new Position(0, 1, 0));
                lastDirection = Direction.POSITIVE_Y;
            } else {
                lastDirection = intToHorizontalDirection(axis);
                position = position.delta(HORIZONTAL_DIRECTIONS[axis]);
            }
            depth--;
        }

        leafPositions.add(position.delta(DIRECTIONS[oppositeIndex(lastDirection)]));
    }

    private void placeLeaves(TreeConfig config, TreeCube tree, List<Position> leafPositions) {
        for (Position leafPosition : leafPositions) {
            Material initialLeaf = chooseLeafMaterial(config);
            Position topLeaf = leafPosition.delta(new Position(0, 1, 0));
            if (isPlacingValid(config, tree, initialLeaf, topLeaf, Direction.STOP)) {
                tree.set(topLeaf, initialLeaf);
            }

            int leafSize = Math.min(1, leafPosition.y() / 3);
            for (int x = leafPosition.x() - leafSize; x <= leafPosition.x() + leafSize; x++) {
                for (int y = leafPosition.y() - leafSize; y <= leafPosition.y() + leafSize; y++) {
                    for (int z = leafPosition.z() - leafSize; z <= leafPosition.z() + leafSize; z++) {
                        Position position = new Position(x, y, z);
                        if (!inBound(tree, position)) {
                            continue;
                        }

                        double falloff = leafSize == 0
                                ? 1.0
                                : Math.max(0.0, Math.min(0.5 * leafPosition.euclideanDistance(position) / leafSize, 1.0));
                        double probability = config.leafDensity() * (1 - falloff);
                        Material leaf = chooseLeafMaterial(config);
                        if (randomDouble() < probability
                                && isPlacingValid(config, tree, leaf, position, Direction.STOP)) {
                            tree.set(position, leaf);
                        }
                    }
                }
            }
        }
    }

    private boolean inBound(TreeCube tree, Position position) {
        return Math.abs(position.x()) <= tree.halfSize()
                && Math.abs(position.z()) <= tree.halfSize()
                && 0 < position.y()
                && position.y() < tree.size();
    }

    private boolean isPlacingValid(TreeConfig config, TreeCube tree,
                                   Material material, Position position, Direction direction) {
        if (!inBound(tree, position) || !tree.isEmpty(position)) {
            return false;
        }
        if (config.isBranch(material)) {
            for (int i = 0; i < DIRECTIONS.length; i++) {
                if (i == oppositeIndex(direction)) {
                    continue;
                }
                Position adjacent = position.delta(DIRECTIONS[i]);
                if (inBound(tree, adjacent) && !tree.isEmpty(adjacent)) {
                    return false;
                }
            }
        }
        return true;
    }

    private Material chooseLeafMaterial(TreeConfig config) {
        int total = 0;
        for (int weight : config.leafProportions()) {
            total += weight;
        }

        int roll = randomInt(1, total);
        int cursor = 0;
        for (int i = 0; i < config.leafMaterials().size(); i++) {
            cursor += config.leafProportions().get(i);
            if (roll <= cursor) {
                return config.leafMaterials().get(i);
            }
        }
        return config.leafMaterials().get(config.leafMaterials().size() - 1);
    }

    private RandomDirection randomDirection() {
        int axis = randomInt(0, 3);
        return new RandomDirection(HORIZONTAL_DIRECTIONS[axis], intToHorizontalDirection(axis));
    }

    private Direction intToHorizontalDirection(int axis) {
        return switch (axis) {
            case 0 -> Direction.POSITIVE_X;
            case 1 -> Direction.POSITIVE_Z;
            case 2 -> Direction.NEGATIVE_X;
            case 3 -> Direction.NEGATIVE_Z;
            default -> Direction.STOP;
        };
    }

    private int oppositeIndex(Direction direction) {
        return switch (direction) {
            case POSITIVE_X -> 1;
            case NEGATIVE_X -> 0;
            case POSITIVE_Y -> 3;
            case NEGATIVE_Y -> 2;
            case POSITIVE_Z -> 5;
            case NEGATIVE_Z -> 4;
            case STOP -> 6;
        };
    }

    private int randomInt(int minInclusive, int maxInclusive) {
        return ThreadLocalRandom.current().nextInt(minInclusive, maxInclusive + 1);
    }

    private double randomDouble() {
        return ThreadLocalRandom.current().nextDouble();
    }

    private record RandomDirection(Position offset, Direction direction) {
    }
}
