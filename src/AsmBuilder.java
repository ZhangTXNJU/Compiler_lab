import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;

public class AsmBuilder {
    private BufferedWriter writer;

    public AsmBuilder(String outputFilePath) throws IOException {
        this.writer = new BufferedWriter(new FileWriter(outputFilePath));
    }

    public void startTextSection() throws IOException {
        writer.write(".text\n");
    }

    public void declareGlobal(String symbol) throws IOException {
        writer.write(".globl " + symbol + "\n");
    }

    public void label(String name) throws IOException {
        writer.write(name + ":\n");
    }

    public void op2(String op, String dest, String lhs, String rhs) throws IOException {
        writer.write("  " + op + " " + dest + ", " + lhs + ", " + rhs + "\n");
    }

    public void addi(String dest, String src, String imm) throws IOException {
        writer.write("  addi " + dest + ", " + src + ", " + imm + "\n");
    }

    public void li(String dest, String imm) throws IOException {
        writer.write("  li " + dest + ", " + imm + "\n");
    }

    public void lw(String dest, String addr) throws IOException {
        writer.write("  lw " + dest + ", " + addr + "\n");
    }

    public void sw(String src, String addr) throws IOException {
        writer.write("  sw " + src + ", " + addr + "\n");
    }

    public void mv(String dest, String src) throws IOException {
        writer.write("  mv " + dest + ", " + src + "\n");
    }

    public void la(String dest, String symbol) throws IOException {
        writer.write("  la " + dest + ", " + symbol + "\n");
    }

    public void ecall() throws IOException {
        writer.write("  ecall\n");
    }

    public void global(String name, long value) throws IOException {
        writer.write(".data\n");
        writer.write(name + ":\n");
        writer.write("  .word " + value + "\n");
    }

    public void close() throws IOException {
        writer.close();
    }
}