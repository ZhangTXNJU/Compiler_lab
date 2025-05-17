int g = 1;

int main() {
    int a = g + 2;  // a = 3
    int b = a + g;  // b = 4
    a = b + a;      // a = 7
    g = a + b;      // g = 11 (全局写回)
    b = g - a;      // b = 4
    return g + b;   // return 15
}
