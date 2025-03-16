import org.antlr.v4.runtime.*;
import org.antlr.v4.runtime.tree.*;

import java.io.IOException;

class MyErrorListener extends BaseErrorListener {
    private boolean hasError = false;

    @Override
    public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line, int charPositionInLine, String msg, RecognitionException e) {
        System.out.println("Error type B at Line " + line + ": " + msg);
        hasError = true;
    }

    public boolean hasError() {
        return hasError;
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
        SysYLexer lexer = new SysYLexer(input);
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        SysYParser parser = new SysYParser(tokens);

        // 移除默认的错误监听器，添加自定义的错误监听器
        parser.removeErrorListeners();
        MyErrorListener errorListener = new MyErrorListener();
        parser.addErrorListener(errorListener);

        ParseTree tree = parser.program();

//        if (!errorListener.hasError()) {
//            // 如果没有语法错误，进行代码格式化
//            CodeFormatter formatter = new CodeFormatter();
//            formatter.visit(tree);
//        }
    }
}