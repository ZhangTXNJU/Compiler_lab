const int p = 0x10; // 16
int q = 25;

int main() {
    int p = 5; // 局部变量遮蔽const
    int result = p + q; // 局部p + 全局q
    return result; // 应为 30
}
