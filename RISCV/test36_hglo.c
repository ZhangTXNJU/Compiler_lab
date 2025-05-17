int gA = -0x2A;    // 42
int gB = 033;     // 27
const int gC = 50;
int gD = 0x7F;    // 127

int main() {
    const int x = 011, y = -0x14, z = 23, w = 6, u = 0x3;

    int ans = (gA * (x + y - z) / (w % -gB + 1)
              + (gC % y - gD * z) % (x + u - gB)) * (gA - gC);

    return ans;
}
