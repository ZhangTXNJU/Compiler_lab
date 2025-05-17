int main() {
    int a = 100000, b = -100000, c = 54321, d = -12345, e = 1;
    int r = a + b + c + d + e + 1;
    r = r + (a + c) + (b + d) + (e + r) + -1;
    r = r + a + b + c + d + e + r + 23;

    return r;
}
