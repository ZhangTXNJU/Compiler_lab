int main() {
    int a = 1234, b = -567, c = 42, d = -13, e = 3;
    int r = a * b * c * d * e;
    r = r * (a + d) * (b - c);
    r = r * a * b * c * d * e;

    return r;
}
