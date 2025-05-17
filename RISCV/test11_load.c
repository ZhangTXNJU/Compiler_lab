int g1 = 42, g2 = -123, g3 = 10007, g4 = -9999, g5 = 0;
int g6 = 31415, g7 = -27182, g8 = 16180, g9 = -14142, g10 = 17320;

int main() {
    int a = g1, b = g2, c = g3, d = g4, e = g5;
    int f = g6, h = g7, i = g8, j = g9, k = g10;

    int res = a + b - c + d - e + f - h + i - j + k;
    res = res + g1 - g2 + g3 - g4 + g5 + g6 - g7 + g8 - g9 + g10;

    return res;
}
