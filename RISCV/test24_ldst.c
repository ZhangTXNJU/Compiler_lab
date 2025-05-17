int g1 = 100, g2 = 200;

int main() {
    int a = g1 + 1;  // a = 101
    int b = g2 + 2;  // b = 202
    a = a + b;       // a = 303
    g1 = a - b;      // g1 = 101 (写回全局)
    g2 = g1 + a;     // g2 = 404 (写回全局)
    return g1 + g2;  // return 505
}
