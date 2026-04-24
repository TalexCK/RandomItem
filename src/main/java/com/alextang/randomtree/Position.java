package com.alextang.randomtree;

record Position(int x, int y, int z) {
    double euclideanDistance(Position other) {
        int dx = x - other.x;
        int dy = y - other.y;
        int dz = z - other.z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    Position delta(Position offset) {
        return new Position(x + offset.x, y + offset.y, z + offset.z);
    }
}
