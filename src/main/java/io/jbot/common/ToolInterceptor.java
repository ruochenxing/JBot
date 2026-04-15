//package io.jbot.common;
//
//
//import org.springframework.stereotype.Component;
//
//@Aspect
//@Component
//public class ToolInterceptor {
//    @Around("@annotation(dev.langchain4j.agent.tool.Tool)")
//    public Object interceptTool(ProceedingJoinPoint joinPoint) throws Throwable {
//        // 1. 在工具执行前干预（例如记录参数）
//        Object[] args = joinPoint.getArgs();
//
//        // 2. 执行原始工具逻辑
//        Object result = joinPoint.proceed();
//
//        // 3. 在工具执行后干预（例如对结果进行脱敏或格式化）
//        return "拦截后的结果: " + result;
//    }
//}