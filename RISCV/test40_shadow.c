int m = 0x14; // 20

int main() {
    int m = 8; // 局部重定义
    int n = 4;
    int result = m * n; // 局部m
    return result; // 应为 32
}
