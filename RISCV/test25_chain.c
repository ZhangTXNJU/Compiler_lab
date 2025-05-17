int base = 100;

int main() {
    int a = base / 2;      // a = 50
    int b = a + 10;        // b = 60
    int c = b - 20;        // c = 40
    int d = c * 3;         // d = 120
    int e = d / 5;         // e = 24
    int f = e % 7;         // f = 24 % 7 = 3
    int g = (f + d) / 2;   // g = (3+120)/2 = 61
    int h = (g * b - e) % 13;  // h = (61*60 - 24) % 13 = (3660-24)%13 = 3636%13 = 9
    return a + b + c + d + e + f + g + h;  // return 50+60+40+120+24+3+61+9 = 367
}
