int main() {
    int a = 999999, b = -999999, c = 123456, d = -654321, e = 0;
    int r = a - b - c - d - e - 89;
    r = r - (a - c) - (b - d) - (e - r) - (13 - 22);
    r = r - a - b - c - 1 - -1 - d - e - r;

    return r;
}
