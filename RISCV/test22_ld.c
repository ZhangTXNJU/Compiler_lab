int main() {
    int a = 1, b = 2, c = 3, d = 4;
    a = b + c;  // a = 5
    b = a * d;  // b = 20
    c = b - a;  // c = 15
    d = c / a;  // d = 3
    a = d % 2;  // a = 1
    return a + b + c + d;  // return 1+20+15+3=39
}
