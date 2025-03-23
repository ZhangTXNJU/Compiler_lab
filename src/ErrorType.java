public enum ErrorType {
    UNDEF_VAR(1),
    UNDEF_FUNC(2),
    REDEF_VAR(3),
    REDEF_FUNC(4),
    ASSIGN_TYPE_MISMATCH(5),
    OP_TYPE_MISMATCH(6),
    RETURN_TYPE_MISMATCH(7),
    PARAM_MISMATCH(8),
    NOT_ARRAY(9),
    NOT_FUNC(10),
    INVALID_ASSIGN_LHS(11);

    private final int code;
    ErrorType(int code) { this.code = code; }
}
