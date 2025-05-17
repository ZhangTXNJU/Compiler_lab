const int x = 0x2A; // 42

int main() {
    const int x = 15; // 局部const遮蔽全局const
    int y = 3;
    int result = x - y; // 用局部x
    return result; // 应为 12
}
