int main() {
    int a = 1000000, b = -999999, c = 12345, d = -1, e = 2;
    int r = a / e / c;
    r = r + b / d;
    r = r / (a / (e + 1));
    r = r / (b / (c + e));

    return r;
}
