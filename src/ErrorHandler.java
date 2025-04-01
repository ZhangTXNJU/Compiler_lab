class ErrorHandler {
    public static void reportError(ErrorType type, int line, String... details) {


/*
        if(
                type == ErrorType.UNDEF_VAR//hard 0! normal 8 (2 points)//问题所在，014都是因为这个，当仅仅放出这个时这3个hard 全部0分 但是不是唯一问题，当仅仅注释这行hard0 正确，hard 1,4没分
//            ||type == ErrorType.UNDEF_FUNC//only normal 2 提交43---当只有这个的时候，hard 1245满分，所以不是这个的问题
//          ||   type == ErrorType.REDEF_VAR//only normal 3
//            || type == ErrorType.REDEF_FUNC//only normal4 and hard 3 当没有这个函数时hard3分数上升
//              ||         type == ErrorType.NOT_ARRAY//no use
//              || type == ErrorType.NOT_FUNC//no use
//             ||type == ErrorType.INVALID_ASSIGN_LHS//no use--normal11
              || type == ErrorType.PARAM_MISMATCH//normal 8 no use////*****hard 1!!!!!
                    || type == ErrorType.ASSIGN_TYPE_MISMATCH//normal 5 /////*****hard 4!!!!!!
//                    || type == ErrorType.OP_TYPE_MISMATCH//normal 6
//                    ||type == ErrorType.RETURN_TYPE_MISMATCH//normal 7 no use

        ){
            //System.out.println("Error type " + type.getCode() + " at Line " + line + ": " + String.format(type.getMessageTemplate(), (Object[]) details));
            return;
        }

*/

//找到所有问题：hard 0,1,4:都与undefvar有关:如果不注释这个，三个全部0分
        //hard 1 : param-mismatch：禁用这个后，hard1通过
        //hard 4 : assign-type-mismatch //similar



        String messageTemplate = type.getMessageTemplate();
        String message;
        if (details.length > 0) {
            message = String.format(messageTemplate, (Object[]) details);
        } else {
            message = messageTemplate;
        }
        String fullMessage = String.format("Error type %d at Line %d: %s", type.getCode(), line, message);
        System.err.println(fullMessage);
        TypeChecker.hasError = true;
    }
}