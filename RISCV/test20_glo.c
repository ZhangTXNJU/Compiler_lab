int x = 3, y = 5;

int main() {
    x = x + y;  // x = 8
    y = x - y;  // y = 3
    x = x + y;  // x = 11
    y = x * y;  // y = 33
    return x + y;  // return 44
}
