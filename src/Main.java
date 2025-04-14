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
        // 检查命令行参数是否包含输入文件路径
        if (args.length < 1) {
            System.err.println("input path is required");
            return;
        }
        // 获取输入文件路径
        String source = args[0];
        // 从文件读取字符流
        CharStream input = CharStreams.fromFileName(source);
        // 创建词法分析器
        SysYLexer lexer = new SysYLexer(input);
        // 创建词法符号流
        CommonTokenStream tokens = new CommonTokenStream(lexer);
        // 创建语法分析器
        SysYParser parser = new SysYParser(tokens);

        // 移除默认错误监听器，添加自定义错误监听器
        parser.removeErrorListeners();
        MyErrorListener errorListener = new MyErrorListener();
        parser.addErrorListener(errorListener);

        // 构建语法树
        ParseTree tree = parser.program();

        // 检查是否存在语法错误
        if (errorListener.hasError()) {
            System.err.println("Compilation failed due to syntax errors.");
            return;
        }
//
//        // 创建类型检查器实例
//        TypeChecker typeChecker = new TypeChecker();
//        // 对语法树进行类型检查
//        typeChecker.visit(tree);
//
//        // 检查是否存在语义错误
//        if (!typeChecker.hasErrors()) {
//            System.err.println("No semantic errors in the program!");
//        }

        // 在main方法中添加
        // 修改main方法中的IRGenerator使用部分
        try (IRGenerator generator = new IRGenerator(args[1])) {
            generator.visit(tree);
        }

        // 如果没有语法和语义错误，进行代码格式化
//        CodeFormatter formatter = new CodeFormatter();
//        formatter.visit(tree);
    }
}