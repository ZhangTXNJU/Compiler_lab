import org.antlr.v4.runtime.*;
import org.antlr.v4.runtime.tree.*;
import org.bytedeco.llvm.LLVM.LLVMModuleRef;
import org.bytedeco.llvm.LLVM.LLVMValueRef;
import org.llvm4j.llvm4j.Module;
import org.bytedeco.llvm.LLVM.LLVMBasicBlockRef;
import org.bytedeco.llvm.LLVM.LLVMModuleRef;
import org.bytedeco.llvm.LLVM.LLVMValueRef;


import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.bytedeco.llvm.global.LLVM.LLVMGetFirstFunction;
import static org.bytedeco.llvm.global.LLVM.LLVMGetFirstGlobal;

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
        if (args.length < 2) {
            System.err.println("Usage: java Main <input SysY file> <output ASM file>");
            return;
        }

        // 获取输入文件路径和输出文件路径
        String source = args[0];
        String output = args[1];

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
        LLVMModuleRef moduleRef;

        // 使用 IRGenerator 生成 IR 并写入 output 文件
//        try (IRGenerator generator = new IRGenerator(output)) {
//            //generator.visit(tree);
//            moduleRef = generator.getMod(tree).getRef();
//        }


        IRGenerator generator = new IRGenerator(output);




         // 这里需要从前面的步骤中获取实际的Module对象
        //var moduleRef = mod.getRef();
//        try {
//            IRToRISCVConverter converter = new IRToRISCVConverter(moduleRef, output);
//            converter.convert();
//        } catch (IOException e) {
//            e.printStackTrace();
//        }



        moduleRef = generator.getMod(tree).getRef();
        IROptimizer optimizer = new IROptimizer(moduleRef);
        optimizer.optimize(output);






//        Module test = generator.getMod(tree);
//        // 创建优化器
//        RISCVOptimize optimizer = new RISCVOptimize(test);
//
//        // 执行优化
//        optimizer.optimize();
//        optimizer.writeToFile(output);

    }
}