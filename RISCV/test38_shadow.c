int b = 077; // 八进制 63

int main() {
    const int b = 20; // 局部const遮蔽全局b
    int c = 7;
    int result = b * c; // 用的是局部b
    return result; // 应为 140
}
