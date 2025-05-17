const int a = 0x1F; // 31

int main() {
    int a = 10; // 局部重定义遮蔽const
    int b = 5;
    int result = a + b; // 用的是局部a
    return result; // 应为 15
}
