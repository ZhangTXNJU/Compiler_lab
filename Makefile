include Makefile.git

# ANTLR configuration
ANTLR_JAR=/usr/local/lib/antlr-*-complete.jar
ANTLR=java -jar $(ANTLR_JAR) -listener -visitor -long-messages

# LLVM4J and dependencies
KOTLIN_JAR=lib/kotlin-stdlib-1.9.0.jar
JAVACPP_JAR=lib/javacpp-1.5.7.jar
JAVACPP_PLATFORM_JAR=lib/javacpp-1.5.7-linux-x86_64.jar
LLVM_JAR=lib/llvm-13.0.1-1.5.7.jar
LLVM_PLATFORM_JAR=lib/llvm-13.0.1-1.5.7-linux-x86_64.jar
LLVM_PLATFORM_ALL_JAR=lib/llvm-platform-13.0.1-1.5.7.jar
LLVM4J_JAR=lib/llvm4j-0.1.1-SNAPSHOT.jar

# Combined classpath
CLASSPATH=$(ANTLR_JAR):$(KOTLIN_JAR):$(JAVACPP_JAR):$(JAVACPP_PLATFORM_JAR):$(LLVM_JAR):$(LLVM_PLATFORM_JAR):$(LLVM_PLATFORM_ALL_JAR):$(LLVM4J_JAR)

# Domain configuration
DOMAINNAME=oj.compilers.cpl.icu
JAVAC=javac -g
JAVA=java

# Source files
PFILE=$(shell find . -name "SysYParser.g4")
LFILE=$(shell find . -name "SysYLexer.g4")
JAVAFILE=$(shell find . -name "*.java")
ANTLRPATH=$(shell find /usr/local/lib -name "antlr-*-complete.jar")

compile: antlr
	$(call git_commit,"make")
	mkdir -p classes
	$(JAVAC) -classpath $(CLASSPATH) $(JAVAFILE) -d classes

run: compile
	$(JAVA) -classpath ./classes:$(CLASSPATH) Main $(FILEPATH)

antlr: $(LFILE) $(PFILE)
	$(ANTLR) $(PFILE) $(LFILE)

test: compile
	$(call git_commit, "test")
	nohup $(JAVA) -classpath ./classes:$(CLASSPATH) Main ./tests/test1.sysy &

clean:
	rm -f src/*.tokens
	rm -f src/*.interp
	rm -f src/SysYLexer.java src/SysYParser.java src/SysYParserBaseListener.java src/SysYParserBaseVisitor.java src/SysYParserListener.java src/SysYParserVisitor.java
	rm -rf classes
	rm -rf out
	rm -rf src/.antlr

submit: clean
	git gc
	bash submit.sh

.PHONY: compile antlr test run clean submit