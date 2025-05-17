int g1, g2, g3, g4, g5, g6, g7, g8, g9, g10;

int main() {
    int a = 12345, b = -54321, c = 67890, d = -9876, e = 0;
    g1 = a + b;
    g2 = c - d;
    g3 = g1 * g2;
    g4 = g3 / (e + 1);
    g5 = g4 + a - d;
    g6 = g5 * (b + c - e);
    g7 = g6 + g1 - g2;
    g8 = g7 * g3;
    g9 = g8 - g4 + g5;
    g10 = g9 + g6 - g1;

    return g10;
}
