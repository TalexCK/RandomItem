#include <cstdlib>
#include <fstream>
#include <random>
#include <string>
#include <vector>

// @randomitem description 随机生成一棵树，以玩家看向方块上方为根部
// @randomitem arg style enum default,cherry default 树类型
// @randomitem arg size int 5 31 9 生成空间尺寸，建议使用奇数

struct Block {
    int x;
    int y;
    int z;
    std::string material;
};

int main(int argc, char** argv) {
    std::string style = "default";
    int size = 9;
    if (argc >= 2) {
        style = argv[1];
    }
    if (argc >= 3) {
        try {
            size = std::stoi(argv[2]);
        } catch (...) {
            size = 9;
        }
    }
    if (size < 5) size = 5;
    if (size > 31) size = 31;
    if (size % 2 == 0) size += 1;

    const char* output = std::getenv("RANDOMITEM_OUTPUT");
    std::ofstream file(output ? output : "output.mcfunction");

    std::mt19937 rng(std::random_device{}());
    std::uniform_int_distribution<int> side(-1, 1);
    std::vector<std::string> leaves = {
        "oak_leaves[persistent=true]",
        "jungle_leaves[persistent=true]",
        "azalea_leaves[persistent=true]",
        "flowering_azalea_leaves[persistent=true]"
    };
    std::string branch = "spruce_fence";
    if (style == "cherry") {
        leaves = {"cherry_leaves[persistent=true]"};
        branch = "dark_oak_fence";
    }

    int height = std::max(4, size - 2);
    file << "setblock ~ ~ ~ pale_oak_fence\n";
    for (int y = 1; y <= height; ++y) {
        file << "setblock ~ ~" << y << " ~ " << branch << "\n";
    }

    int crownY = height + 1;
    int radius = std::max(1, size / 4);
    for (int x = -radius; x <= radius; ++x) {
        for (int y = -radius; y <= radius; ++y) {
            for (int z = -radius; z <= radius; ++z) {
                int dist = std::abs(x) + std::abs(y) + std::abs(z);
                if (dist > radius + 1) continue;
                std::string leaf = leaves[std::uniform_int_distribution<int>(0, leaves.size() - 1)(rng)];
                file << "setblock ~" << x
                     << " ~" << (crownY + y)
                     << " ~" << z
                     << " " << leaf << "\n";
            }
        }
    }

    for (int i = 0; i < std::max(2, size / 3); ++i) {
        int x = side(rng);
        int z = side(rng);
        if (x == 0 && z == 0) x = 1;
        int y = std::uniform_int_distribution<int>(2, height)(rng);
        file << "setblock ~" << x << " ~" << y << " ~" << z << " " << branch << "\n";
        file << "setblock ~" << (x * 2) << " ~" << y << " ~" << (z * 2)
             << " " << leaves[std::uniform_int_distribution<int>(0, leaves.size() - 1)(rng)] << "\n";
    }

    return 0;
}
