int main() {
    int i = 0, j = 0, cnt = 0;
    while (i < 3) {
        j = 0;
        while (j < 3) {
            if ((i + j) % 2 == 0) {
                cnt = cnt + 1;
            }
            j = j + 1;
        }
        i = i + 1;
    }
    return cnt; // expect: 5 (positions: (0,0),(0,2),(1,1),(2,0),(2,2))
}
