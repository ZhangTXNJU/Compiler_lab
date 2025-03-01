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
import org.antlr.v4.runtime.*;
import org.antlr.v4.runtime.CharStreams;
import java.io.IOException;
import java.util.List;

// 自定义错误监听器
class MyErrorListener extends BaseErrorListener {
    @Override
    public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line, int charPositionInLine, String msg, RecognitionException e) {
        System.err.println("Error type A at Line " + line + ": " + msg);
    }
}

public class Main {
    public static void main(String[] args) throws IOException {
        if (args.length < 1) {
            System.err.println("input path is required");
            return;
        }
        String source = args[0];
        CharStream input = CharStreams.fromFileName(source);
        SysYLexer sysYLexer = new SysYLexer(input);

        // 移除默认的错误监听器，添加自定义的错误监听器
        sysYLexer.removeErrorListeners();
        MyErrorListener myErrorListener = new MyErrorListener();
        sysYLexer.addErrorListener(myErrorListener);

        // 获取所有token
        List<? extends Token> myTokens = sysYLexer.getAllTokens();

        // 检查是否有错误信息
        if (sysYLexer.getNumberOfSyntaxErrors() > 0) {
            // 已经在自定义错误监听器中输出错误信息
        } else {
            for (Token t : myTokens) {
                printSysYTokenInformation(t);
            }
        }
    }

    private static void printSysYTokenInformation(Token t) {
        String tokenType = SysYLexer.VOCABULARY.getSymbolicName(t.getType());
        String tokenText = t.getText();
        if (tokenType.equals("INTEGER_CONST")) {
            if (tokenText.startsWith("0x") || tokenText.startsWith("0X")) {
                tokenText = Integer.parseInt(tokenText.substring(2), 16) + "";
            } else if (tokenText.startsWith("0") && tokenText.length() > 1) {
                tokenText = Integer.parseInt(tokenText, 8) + "";
            }
        }
        System.err.println(tokenType + " " + tokenText + " at Line " + t.getLine() + ".");
    }
}

