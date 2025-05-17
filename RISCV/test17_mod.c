int main() {
    int a = 987654, b = -123456, c = 12345, d = -6789, e = 2;
    int r = a % c;
    r = r + b % d;
    r = r + (a % (e + 1)) - (b % (c - e));
    r = r + a % b - c % d + e % (a - b + c - d);

    return r;
}
