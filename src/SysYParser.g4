parser grammar SysYParser;

options {
    tokenVocab = SysYLexer;
}

program
   : compUnit
   ;

compUnit
   : (funcDef | decl)+ EOF
   ;

decl
   : constDecl
   | varDecl
   ;

constDecl
   : 'const' bType constDef (',' constDef)* ';'
   ;

varDecl
   : bType varDef (',' varDef)* ';'
   ;

constDef
   : IDENT ('[' constExp ']')* '=' constInitVal
   ;

varDef
   : IDENT ('[' constExp ']')* ('=' initVal)?
   ;

constInitVal
   : constExp
   | '{' constInitVal (',' constInitVal)* '}'
   ;

initVal
   : exp
   | '{' initVal (',' initVal)* '}'
   ;

bType
   : 'int'
   ;

funcDef
   : funcType IDENT '(' funcFParams? ')' block
   ;

funcType
   : 'void'
   | 'int'
   ;

funcFParams
   : funcFParam (',' funcFParam)*
   ;

funcFParam
   : bType IDENT ('[' ']')*
   ;

block
   : '{' blockItem* '}'
   ;

blockItem
   : decl
   | stmt
   ;

stmt
   : lVal '=' exp ';'
   | 'if' '(' cond ')' stmt ('else' stmt)?
   | 'while' '(' cond ')' stmt
   | 'break' ';'
   | 'continue' ';'
   | 'return' exp? ';'
   | block
   | ';'
   ;

exp
   : lVal
   | number
   | IDENT L_PAREN funcRParams? R_PAREN
   | unaryOp exp
   | exp (MUL | DIV | MOD) exp
   | exp (PLUS | MINUS) exp
   ;

cond
   : exp
   | cond (LT | GT | LE | GE) cond
   | cond (EQ | NEQ) cond
   | cond AND cond
   | cond OR cond
   ;

lVal
   : IDENT ('[' exp ']')*
   ;

number
   : INTEGER_CONST
   ;

unaryOp
   : PLUS
   | MINUS
   | NOT
   ;

funcRParams
   : param (COMMA param)*
   ;

param
   : exp
   ;

constExp
   : exp
   ;
