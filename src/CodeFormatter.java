import org.antlr.v4.runtime.tree.*;

import java.util.List;

public class CodeFormatter extends SysYParserBaseVisitor<Void> {
    private int indentLevel = 0;
    private boolean firstFunction = true;

    @Override
    public Void visitProgram(SysYParser.ProgramContext ctx) {
        visitChildren(ctx);
        return null;
    }



    @Override
    public Void visitBlock(SysYParser.BlockContext ctx) {
        // 获取父节点
        ParseTree parent = ctx.getParent();
        if (!(parent instanceof SysYParser.StmtContext) ||
                ((SysYParser.StmtContext) parent).IF() == null &&
                        ((SysYParser.StmtContext) parent).WHILE() == null &&
                        ((SysYParser.StmtContext) parent).ELSE() == null) {
            // 如果父节点为空，或者父节点不是 if、while、else 语句的一部分，左花括号单独一行
            System.out.println("{");
        } else {
            // 否则，左花括号前面有一个空格
            System.out.println(" {");
        }
        indentLevel++;
        visitChildren(ctx);
        indentLevel--;
        printIndent();
        System.out.println("}");
        return null;
    }

   // @Override
//    public Void visitStmt(SysYParser.StmtContext ctx) {
//        printIndent();
//        if (ctx.lVal() != null) {
//            visit(ctx.lVal());
//            System.out.print(" = ");
//            visit(ctx.exp());
//            System.out.println(";");
//        } else if (ctx.IF() != null) {
//            System.out.print("if (");
//            visit(ctx.cond());
//            System.out.print(") ");
//            if (ctx.stmt(0).block() != null) {
//                visit(ctx.stmt(0).block());
//            } else {
//                System.out.println();
//                indentLevel++;
//                printIndent();
//                visit(ctx.stmt(0));
//                indentLevel--;
//            }
//            if (ctx.ELSE() != null) {
//                printIndent();
//                if (ctx.stmt(1).IF() != null) {
//                    System.out.print("else if (");
//                    visit(ctx.stmt(1).cond());
//                    System.out.print(") ");
//                    if (ctx.stmt(1).stmt(0).block() != null) {
//                        visit(ctx.stmt(1).stmt(0).block());
//                    } else {
//                        System.out.println();
//                        indentLevel++;
//                        printIndent();
//                        visit(ctx.stmt(1).stmt(0));
//                        indentLevel--;
//                    }
//                } else {
//                    System.out.print("else ");
//                    if (ctx.stmt(1).block() != null) {
//                        visit(ctx.stmt(1).block());
//                    } else {
//                        System.out.println();
//                        indentLevel++;
//                        printIndent();
//                        visit(ctx.stmt(1));
//                        indentLevel--;
//                    }
//                }
//            }
//        } else if (ctx.WHILE() != null) {
//            System.out.print("while (");
//            visit(ctx.cond());
//            System.out.print(") ");
//            if (ctx.stmt(0).block() != null) {
//                visit(ctx.stmt(0).block());
//            } else {
//                System.out.println();
//                indentLevel++;
//                printIndent();
//                visit(ctx.stmt(0));
//                indentLevel--;
//            }
//        } else if (ctx.BREAK() != null) {
//            System.out.println("break;");
//        } else if (ctx.CONTINUE() != null) {
//            System.out.println("continue;");
//        } else if (ctx.RETURN() != null) {
//            System.out.print("return");
//            if (ctx.exp() != null) {
//                System.out.print(" ");
//                visit(ctx.exp());
//            }
//            System.out.println(";");
//        } else if (ctx.block() != null) {
//            visit(ctx.block());
//        } else if (ctx.SEMICOLON() != null) {
//            System.out.println(";");
//        }
//        return null;
//    }
    @Override
    public Void visitStmt(SysYParser.StmtContext ctx) {
        printIndent();
        if (ctx.lVal() != null) {
            visit(ctx.lVal());
            System.out.print(" = ");
            visit(ctx.exp());
            System.out.println(";");
        } else if (ctx.IF() != null) {
            System.out.print("if (");
            visit(ctx.cond());
            System.out.print(") ");
            if (ctx.stmt(0).block() != null) {
                // 如果 if 语句后面是代码块，直接访问代码块，不额外增加缩进
                visit(ctx.stmt(0).block());
            } else {
                // 如果 if 语句后面不是代码块，换行并增加缩进
                System.out.println();
                indentLevel++;
                printIndent();
                visit(ctx.stmt(0));
                indentLevel--;
            }
            if (ctx.ELSE() != null) {
                printIndent();
                if (ctx.stmt(1).IF() != null) {
                    System.out.print("else if (");
                    visit(ctx.stmt(1).cond());
                    System.out.print(") ");
                    if (ctx.stmt(1).stmt(0).block() != null) {
                        // 如果 else if 语句后面是代码块，直接访问代码块，不额外增加缩进
                        visit(ctx.stmt(1).stmt(0).block());
                    } else {
                        // 如果 else if 语句后面不是代码块，换行并增加缩进
                        System.out.println();
                        indentLevel++;
                        printIndent();
                        visit(ctx.stmt(1).stmt(0));
                        indentLevel--;
                    }
                } else {
                    System.out.print("else ");
                    if (ctx.stmt(1).block() != null) {
                        // 如果 else 语句后面是代码块，直接访问代码块，不额外增加缩进
                        visit(ctx.stmt(1).block());
                    } else {
                        // 如果 else 语句后面不是代码块，换行并增加缩进
                        System.out.println();
                        indentLevel++;
                        printIndent();
                        visit(ctx.stmt(1));
                        indentLevel--;
                    }
                }
            }
        } else if (ctx.WHILE() != null) {
            System.out.print("while (");
            visit(ctx.cond());
            System.out.print(") ");
            if (ctx.stmt(0).block() != null) {
                // 如果 while 语句后面是代码块，直接访问代码块，不额外增加缩进
                visit(ctx.stmt(0).block());
            } else {
                // 如果 while 语句后面不是代码块，换行并增加缩进
                System.out.println();
                indentLevel++;
                printIndent();
                visit(ctx.stmt(0));
                indentLevel--;
            }
        } else if (ctx.BREAK() != null) {
            System.out.println("break;");
        } else if (ctx.CONTINUE() != null) {
            System.out.println("continue;");
        } else if (ctx.RETURN() != null) {
            System.out.print("return");
            if (ctx.exp() != null) {
                System.out.print(" ");
                visit(ctx.exp());
            }
            System.out.println(";");
        } else if (ctx.block() != null) {
            visit(ctx.block());
        } else if (ctx.SEMICOLON() != null) {
            System.out.println(";");
        }
        return null;
    }

    @Override
    public Void visitDecl(SysYParser.DeclContext ctx) {
        printIndent();
        visitChildren(ctx);
        System.out.println();
        return null;
    }

    @Override
    public Void visitVarDef(SysYParser.VarDefContext ctx) {
        System.out.print(ctx.IDENT().getText());
        if (ctx.L_BRACKT() != null) {
            for (int i = 0; i < ctx.L_BRACKT().size(); i++) {
                System.out.print("[");
                visit(ctx.constExp(i));
                System.out.print("]");
            }
        }
        if (ctx.ASSIGN() != null) {
            System.out.print(" = ");
            visit(ctx.initVal());
        }
        System.out.println(";");
        return null;
    }

    @Override
    public Void visitConstDef(SysYParser.ConstDefContext ctx) {
        System.out.print("const int " + ctx.IDENT().getText());
        if (ctx.L_BRACKT() != null) {
            for (int i = 0; i < ctx.L_BRACKT().size(); i++) {
                System.out.print("[");
                visit(ctx.constExp(i));
                System.out.print("]");
            }
        }
        System.out.print(" = ");
        visit(ctx.constInitVal());
        System.out.println(";");
        return null;
    }

    @Override
    public Void visitFuncDef(SysYParser.FuncDefContext ctx) {
        if (!firstFunction) {
            System.out.println();
        }
        firstFunction = false;
        printIndent();
        System.out.print(ctx.funcType().getText() + " " + ctx.IDENT().getText() + "(");
        if (ctx.funcFParams() != null) {
            visit(ctx.funcFParams());
        }
        System.out.print(")");
    //    indentLevel++;
        visit(ctx.block());
    //    indentLevel--;
        printIndent();
        System.out.println("}");
        return null;
    }

    @Override
    public Void visitFuncFParams(SysYParser.FuncFParamsContext ctx) {
        for (int i = 0; i < ctx.funcFParam().size(); i++) {
            if (i > 0) {
                System.out.print(", ");
            }
            visit(ctx.funcFParam(i));
        }
        return null;
    }
    //@Override
//    public Void visitChildren(RuleNode node){
//        System.out.println("\n" +"visitChildren:" + node.getText());
//        return super.visitChildren(node);
//    }


//    @Override
//    public Void visitTerminal(RuleNode node){
//        System.out.println("\n" +"visitChildren:" + node.getText());
//        return super.visitTerminal(node);
//    }
    @Override
    public Void visitExp(SysYParser.ExpContext ctx) {
        if (ctx.getChildCount() == 3 && ctx.getChild(0).getText().equals("(")) {
            System.out.print("(");
            visit(ctx.getChild(1));
            System.out.print(")");
        } else if (ctx.unaryOp() != null) {
            System.out.print(ctx.unaryOp().getText());
            // 假设 ctx.exp() 返回一个列表，遍历列表并访问每个元素
            List<SysYParser.ExpContext> expList = ctx.exp();
            if (expList != null && !expList.isEmpty()) {
                for (SysYParser.ExpContext exp : expList) {
                    visit(exp);
                }
            }
        } else if (ctx.getChildCount() == 3 && isBinaryOperator(ctx.getChild(1).getText())) {
            visit(ctx.getChild(0));
            System.out.print(" " + ctx.getChild(1).getText() + " ");
            visit(ctx.getChild(2));
        } else {
            super.visitExp(ctx);
        }
        return null;
    }


    private boolean isBinaryOperator(String op) {
        return op.equals("+") || op.equals("-") || op.equals("*") || op.equals("/") || op.equals("%") ||
                op.equals("=") || op.equals("==") || op.equals("!=") || op.equals("<") || op.equals(">") ||
                op.equals("<=") || op.equals(">=") || op.equals("&&") || op.equals("||");
    }

    private void printIndent() {
        for (int i = 0; i < indentLevel; i++) {
            System.out.print("    ");
        }
    }
}
/*
public class CodeFormatter extends SysYParserBaseVisitor<Void> {
    private int indentLevel = 0;
    private boolean firstFunction = true;

    @Override
    public Void visitProgram(SysYParser.ProgramContext ctx) {
        visitChildren(ctx);
        return null;
    }

    @Override
    public Void visitBlock(SysYParser.BlockContext ctx) {
        System.out.println(" {");
        indentLevel++;
        visitChildren(ctx);
        indentLevel--;
        printIndent();
        System.out.println("}");
        return null;
    }

    @Override
    public Void visitStmt(SysYParser.StmtContext ctx) {
        printIndent();
        if (ctx.lVal() != null) {
            visit(ctx.lVal());
            System.out.print(" = ");
            visit(ctx.exp());
            System.out.println(";");
        } else if (ctx.IF() != null) {
            System.out.print("if (");
            visit(ctx.cond());
            System.out.print(") ");
            if (ctx.stmt(0).block() != null) {
                visit(ctx.stmt(0).block());
            } else {
                System.out.println();
                indentLevel++;
                visit(ctx.stmt(0));
                indentLevel--;
            }
            if (ctx.ELSE() != null) {
                printIndent();
                System.out.print("else ");
                if (ctx.stmt(1).block() != null) {
                    visit(ctx.stmt(1).block());
                } else {
                    System.out.println();
                    indentLevel++;
                    visit(ctx.stmt(1));
                    indentLevel--;
                }
            }
        } else if (ctx.WHILE() != null) {
            System.out.print("while (");
            visit(ctx.cond());
            System.out.print(") ");
            if (ctx.stmt(0).block() != null) {
                visit(ctx.stmt(0).block());
            } else {
                System.out.println();
                indentLevel++;
                visit(ctx.stmt(0));
                indentLevel--;
            }
        } else if (ctx.BREAK() != null) {
            System.out.println("break;");
        } else if (ctx.CONTINUE() != null) {
            System.out.println("continue;");
        } else if (ctx.RETURN() != null) {
            System.out.print("return");
            if (ctx.exp() != null) {
                System.out.print(" ");
                visit(ctx.exp());
            }
            System.out.println(";");
        } else if (ctx.block() != null) {
            visit(ctx.block());
        } else if (ctx.SEMICOLON() != null) {
            System.out.println(";");
        }
        return null;
    }

    @Override
    public Void visitDecl(SysYParser.DeclContext ctx) {
        printIndent();
        visitChildren(ctx);
        System.out.println();
        return null;
    }

    @Override
    public Void visitVarDef(SysYParser.VarDefContext ctx) {
        System.out.print(ctx.IDENT().getText());
        if (ctx.L_BRACKT() != null) {
            for (int i = 0; i < ctx.L_BRACKT().size(); i++) {
                System.out.print("[");
                visit(ctx.constExp(i));
                System.out.print("]");
            }
        }
        if (ctx.ASSIGN() != null) {
            System.out.print(" = ");
            visit(ctx.initVal());
        }
        System.out.println(";");
        return null;
    }

    @Override
    public Void visitConstDef(SysYParser.ConstDefContext ctx) {
        System.out.print("const int " + ctx.IDENT().getText());
        if (ctx.L_BRACKT() != null) {
            for (int i = 0; i < ctx.L_BRACKT().size(); i++) {
                System.out.print("[");
                visit(ctx.constExp(i));
                System.out.print("]");
            }
        }
        System.out.print(" = ");
        visit(ctx.constInitVal());
        System.out.println(";");
        return null;
    }

    @Override
    public Void visitFuncDef(SysYParser.FuncDefContext ctx) {
        if (!firstFunction) {
            System.out.println();
        }
        firstFunction = false;
        printIndent();
        System.out.print(ctx.funcType().getText() + " " + ctx.IDENT().getText() + "(");
        if (ctx.funcFParams() != null) {
            visit(ctx.funcFParams());
        }
        System.out.println(") {");
        indentLevel++;
        visit(ctx.block());
        indentLevel--;
        printIndent();
        System.out.println("}");
        return null;
    }

    private void printIndent() {
        for (int i = 0; i < indentLevel; i++) {
            System.out.print("    ");
        }
    }
}
*/
