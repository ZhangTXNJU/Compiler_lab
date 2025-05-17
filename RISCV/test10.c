int main() {
  int a1 = 1, a2 = 2, a3 = 3, a4 = 4, a5 = 5;
  int a6 = 6, a7 = 7, a8 = 8, a9 = 9, a10 = 10;
  int a11 = 11, a12 = 12, a13 = 13, a14 = 14, a15 = 15;
  int a16 = 16, a17 = 17, a18 = 18, a19 = 19, a20 = 20;
  int a21 = 21, a22 = 22, a23 = 23, a24 = 24, a25 = 25;
  int a26 = 26, a27 = 27, a28 = 28, a29 = 29, a30 = 30;

  int sum = 0;
  int i = 0;

  while (i < 10) {
    int temp1 = a1 + a2 + a3;
    int temp2 = a4 + a5 + a6;
    int temp3 = a7 + a8 + a9;
    int temp4 = a10 + a11 + a12;
    int temp5 = a13 + a14 + a15;

    if (i % 2 == 0) {
      sum = sum + temp1 + temp3;
      a1 = a1 + 1;
      a3 = a3 + 2;
      a5 = a5 + 3;
    } else {
      sum = sum + temp2 + temp4 + temp5;
      a6 = a6 + 4;
      a9 = a9 + 5;
    }

    a16 = a16 + a17 + i;
    a18 = a18 + a19 + a20;
    a21 = a21 + a22 + a23;
    a24 = a24 + a25 + a26;
    a27 = a27 + a28 + a29 + a30;

    i = i + 1;
  }

  return sum % 256;
}
