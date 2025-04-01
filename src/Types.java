import java.util.List;

// Types.java
// 抽象类型类
abstract class Type {
    public abstract boolean isAssignableFrom(Type other);
}

// 整数类型
class IntType extends Type {
    private static final IntType instance = new IntType();
    private IntType() {}
    public static IntType getInstance() { return instance; }
    @Override
    public boolean isAssignableFrom(Type other) {
        if(other instanceof ArrayType && ((ArrayType) other).getDimensions() == 0) {
            return true;
        }
        return other instanceof IntType;
    }
}

// 数组类型
class ArrayType extends Type {
    private final Type elementType;
    private final int dimensions;

    public ArrayType(Type elementType, int dimensions) {
        this.elementType = elementType;
        this.dimensions = dimensions;
    }

    @Override
    public boolean isAssignableFrom(Type other) {
        if (other instanceof ArrayType) {
            ArrayType otherArray = (ArrayType) other;
            return dimensions == otherArray.dimensions
                    && elementType.isAssignableFrom(otherArray.elementType);
        } else if(other instanceof IntType && dimensions == 0) {
            return true;
        }
        return false;
    }

    public Type getElementType() {
        return elementType;
    }

    public int getDimensions() {
        return dimensions;
    }
}


class FunctionType extends Type {
    private final Type returnType;
    private final List<Type> params;

    public FunctionType(Type returnType, List<Type> params) {
        this.returnType = returnType;
        this.params = params;
    }

    public Type getReturnType() {
        return returnType;
    }

    public List<Type> getParams() {
        return params;
    }

    @Override
    public boolean isAssignableFrom(Type other) {
        return other instanceof FunctionType
                && returnType.isAssignableFrom(((FunctionType) other).returnType)
                && params.equals(((FunctionType) other).params);
    }
}

class VoidType extends Type {
    private static final VoidType INSTANCE = new VoidType();

    private VoidType() {}

    public static VoidType getInstance() {
        return INSTANCE;
    }

    @Override
    public boolean isAssignableFrom(Type other) {
        return false;
    }
}


