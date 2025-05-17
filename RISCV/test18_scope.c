int x = 10;

int main() {
    int x = 5;
    x = x + 3;   // 应是局部 x=8
    return x + x + x + x + x;  // return 40
}
