import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.io.FileNotFoundException;


public class Main {
    public static void main(String[] args) {
        // 检查命令行参数是否正确
        if (args.length != 1) {
            System.err.println("Usage: java Main <FILEPATH>");
            System.exit(1);
        }

        String filePath = args[0];

        try (BufferedReader reader = new BufferedReader(new FileReader(filePath))) {
            String line;
            while ((line = reader.readLine()) != null) {
                System.out.println(line);
            }
        } catch (FileNotFoundException e) {
            System.err.println("Error: File not found - " + filePath);
            System.exit(2);
        } catch (IOException e) {
            System.err.println("Error reading file - " + e.getMessage());
            System.exit(3);
        }
    }
}

