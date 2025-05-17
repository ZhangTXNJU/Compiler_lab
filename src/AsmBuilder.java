import java.io.IOException;

class AsmBuilder {
    private final StringBuilder buffer = new StringBuilder();
    private final String outputPath;

    private void output(String str) {
        buffer.append(str);
        System.out.print(str);
    }

    public AsmBuilder(String outputPath) {
        this.outputPath = outputPath;
    }

    public void startDataSection() {
        output(".data\n");
    }

    public void startTextSection() {
        output(".text\n");
    }

    public void declareGlobal(String symbol) {
        output(String.format(".globl %s\n", symbol));
    }

    public void label(String name) {
        output(String.format("%s:\n", name));
    }

    public void global(String name, long value) {
        output(String.format("%s:\n  .word %d\n", name, value));
    }

    public void op2(String op, String dest, String lhs, String rhs) {
        output(String.format("  %s %s, %s, %s\n", op, dest, lhs, rhs));
    }

    public void addi(String dest, String src, String imm) {
        output(String.format("  addi %s, %s, %s\n", dest, src, imm));
    }

    public void li(String dest, String imm) {
        output(String.format("  li %s, %s\n", dest, imm));
    }

    public void lw(String dest, String addr) {
        output(String.format("  lw %s, %s\n", dest, addr));
    }

    public void sw(String src, String addr) {
        output(String.format("  sw %s, %s\n", src, addr));
    }

    public void mv(String dest, String src) {
        output(String.format("  mv %s, %s\n", dest, src));
    }

    public void la(String dest, String symbol) {
        output(String.format("  la %s, %s\n", dest, symbol));
    }

    public void j(String label) {
        output(String.format("  j %s\n", label));
    }

    public void ecall() {
        output("  ecall\n");
    }

    //part4控制流
    public void beq(String rs1, String rs2, String label) {
        output(String.format("  beq %s, %s, %s\n", rs1, rs2, label));
    }

    public void bne(String rs1, String rs2, String label) {
        output(String.format("  bne %s, %s, %s\n", rs1, rs2, label));
    }

    public void blt(String rs1, String rs2, String label) {
        output(String.format("  blt %s, %s, %s\n", rs1, rs2, label));
    }

    public void bgt(String rs1, String rs2, String label) {
        output(String.format("  bgt %s, %s, %s\n", rs1, rs2, label));
    }

    public void ble(String rs1, String rs2, String label) {
        output(String.format("  ble %s, %s, %s\n", rs1, rs2, label));
    }

    public void bge(String rs1, String rs2, String label) {
        output(String.format("  bge %s, %s, %s\n", rs1, rs2, label));
    }

    public void seqz(String rd, String rs) {
        output(String.format("  seqz %s, %s\n", rd, rs));
    }

    public void snez(String rd, String rs) {
        output(String.format("  snez %s, %s\n", rd, rs));
    }

    public void close() throws IOException {
        try (java.io.FileWriter writer = new java.io.FileWriter(outputPath)) {
            writer.write(buffer.toString());
        }
    }
}