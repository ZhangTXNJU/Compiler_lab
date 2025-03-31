TypeChecker设计:

定义的错误类型：


enum ErrorType {
    UNDEF_VAR(1, "Undefined variable: %s"),
    UNDEF_FUNC(2, "Undefined function: %s"),
    REDEF_VAR(3, "Redefined variable: %s"),
    REDEF_FUNC(4, "Redefined function: %s"),
    ASSIGN_TYPE_MISMATCH(5, "Type mismatched for assignment."),
    OP_TYPE_MISMATCH(6, "Type mismatched for operands."),
    RETURN_TYPE_MISMATCH(7, "Type mismatched for return."),
    PARAM_MISMATCH(8, "Function is not applicable for arguments."),
    NOT_ARRAY(9, "Not an array: %s"),
    NOT_FUNC(10, "Not a function: %s"),
    INVALID_ASSIGN_LHS(11, "The left - hand side of an assignment must be a variable.");

    private final int code;
    private final String messageTemplate;

    ErrorType(int code, String messageTemplate) {
        this.code = code;
        this.messageTemplate = messageTemplate;
    }

    public int getCode() {
        return code;
    }

    public String getMessageTemplate() {
        return messageTemplate;
    }
}




## METHODS

### visitStmt

- 条件判断：若第一个child为RETURN，检查return type和后面的exp是否一致；
获取exp 类型的方法：getExpType;
若不一致，报错：err 7
使用一个全局变量存储当前函数的返回类型

- 若为赋值语句，检查如下报错：1.为函数赋值（等号左侧为函数而非variable）报错err 11;
2.赋值号左右两侧类型不匹配,报错err 5;举例：int a; int b[2] = {1,2} ; a = b;这样就报错err 5;


### visitLVal

1.未定义变量 err1;
2.对非数组元素使用下标:err 9;
example:int a ; a[2] = 1; 

### visitVarDecl

1.重复定义变量 err 3;


### visitFuncDef

1.重复定义函数 err 4;


### Type getExpType

返回exp的类型
同时处理exp内部可能有的报错

1.通过unaryOp运算符连接的多个exp类型是否一致，不一致报错err6;
2.Not_func错误：对变量使用函数调用符号：err10;即检查一个如IDENT（）一个ident后面加括号的情况，若
此ident定义了但是不是一个函数，那么报错err10;
3.未定义函数：err 2;
解释：同样是ident()这样的式子，若ident没有定义：报错err 2;

4.检查函数参数列表类型：ident()这样的式子，若ident是函数，那么检查括号内部参数类型与函数定义需要的参数列表
类型是否一致。如果不一致，报错：err 8;


### 其他辅助函数按需要实现


对于getExpType函数，需要处理的情况有：
若，该exp含有+，-，* / %这样的运算符，
对于其每个包含的exp，获取其type并判断是否类型一致（也就是必须全部都是int类型）
exp定义如下：
exp
: L_PAREN exp R_PAREN
| lVal
| number
| IDENT L_PAREN funcRParams? R_PAREN
| unaryOp exp
| exp (MUL | DIV | MOD) exp
| exp (PLUS | MINUS) exp
;