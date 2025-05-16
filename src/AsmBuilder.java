import java.io.IOException;

class AsmBuilder {
    private StringBuilder buffer;
    private String outputFilePath;

    public AsmBuilder(String outputFilePath) {
        this.buffer = new StringBuilder();
        this.outputFilePath = outputFilePath;
    }

    public void startDataSection() {
        buffer.append(".data\n");
    }

    public void startTextSection() {
        buffer.append(".text\n");
    }

    public void declareGlobal(String symbol) {
        buffer.append(String.format(".globl %s\n", symbol));
    }

    public void label(String name) {
        buffer.append(String.format("%s:\n", name));
    }

    public void global(String name, long value) {
        buffer.append(String.format("%s:\n", name));
        buffer.append(String.format("  .word %d\n", value));
    }

    public void op2(String op, String dest, String lhs, String rhs) {
        buffer.append(String.format("  %s %s, %s, %s\n", op, dest, lhs, rhs));
    }

    public void addi(String dest, String src, String imm) {
        buffer.append(String.format("  addi %s, %s, %s\n", dest, src, imm));
    }

    public void li(String dest, String imm) {
        buffer.append(String.format("  li %s, %s\n", dest, imm));
    }

    public void lw(String dest, String addr) {
        buffer.append(String.format("  lw %s, %s\n", dest, addr));
    }

    public void sw(String src, String addr) {
        buffer.append(String.format("  sw %s, %s\n", src, addr));
    }

    public void mv(String dest, String src) {
        buffer.append(String.format("  mv %s, %s\n", dest, src));
    }

    public void la(String dest, String symbol) {
        buffer.append(String.format("  la %s, %s\n", dest, symbol));
    }

    public void ecall() {
        buffer.append("  ecall\n");
    }

    public void close() throws IOException {
        java.io.FileWriter writer = new java.io.FileWriter(outputFilePath);
        writer.write(buffer.toString());
        writer.close();
    }
}
