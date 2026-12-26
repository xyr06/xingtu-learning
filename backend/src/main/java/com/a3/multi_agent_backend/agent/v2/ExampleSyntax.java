package com.a3.multi_agent_backend.agent.v2;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import com.a3.multi_agent_backend.common.BusinessException;

final class ExampleSyntax {
    // Check literal Python integer remainder statements without evaluating lesson code.
    private static final java.util.regex.Pattern REMAINDER=java.util.regex.Pattern.compile(
            "(?<![0-9.a-zA-Z_])([+-]?[0-9]{1,64}) *% *([+-]?[0-9]{1,64}) *(?:==?|为|是|等于) *([+-]?[0-9]{1,64})(?![0-9.])");
    static boolean validRemainders(String text) {
        var matcher=REMAINDER.matcher(java.text.Normalizer.normalize(text,java.text.Normalizer.Form.NFKC).replace('−','-'));
        while(matcher.find()) {
            var x=new java.math.BigInteger(matcher.group(1));
            var divisor=new java.math.BigInteger(matcher.group(2));
            if(divisor.signum()==0) return false;
            var r=x.remainder(divisor);
            if(r.signum()!=0&&r.signum()!=divisor.signum()) r=r.add(divisor);
            if(!r.equals(new java.math.BigInteger(matcher.group(3)))) return false;
        }
        return true;
    }

    static com.fasterxml.jackson.databind.node.ArrayNode scalarSemantics() {
        var rows=ProjectStore.obj().putArray("values");
        for(String value:new String[]{"None","False","0","0.0","''","' '","'0'","'0.00'","'1'","1"}) {
            boolean zero=value.equals("False")||value.equals("0")||value.equals("0.0");
            boolean none=value.equals("None");
            rows.addObject().put("pythonLiteral",value).put("isNone",none).put("equalsNumericZero",zero)
                    .put("truthy",!zero&&!none&&!value.equals("''"));
        }
        return rows;
    }

    // Only the fixed parser is run. Untrusted source goes to stdin and is never evaluated.
    private static final String PARSER = """
            import ast, sys
            source = sys.stdin.buffer.read().decode('utf-8')
            try:
                tree = ast.parse(source)
                compile(tree, '<lesson>', 'exec')
            except (SyntaxError, ValueError, RecursionError):
                sys.exit(2)
            ok = any(isinstance(n, ast.FunctionDef) for n in tree.body)
            ok &= any(isinstance(n, ast.Assert) for n in tree.body)
            sys.exit(0 if ok else 2)
            """;

    static boolean validPython(String code) {
        byte[] bytes=code.getBytes(StandardCharsets.UTF_8);
        if(bytes.length==0||bytes.length>4000) return false;
        var builder=new ProcessBuilder(System.getProperty("agent.python",
                java.io.File.separatorChar=='/'?"python3":"python"),"-I","-S","-c",PARSER)
                .redirectError(ProcessBuilder.Redirect.DISCARD).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        builder.environment().keySet().removeIf(k->!k.equalsIgnoreCase("SystemRoot"));
        Process process=null;
        try {
            process=builder.start();
            try(var in=process.getOutputStream()) {in.write(bytes);}
            if(process.waitFor(4,TimeUnit.SECONDS)) {
                if(process.exitValue()==0) return true;
                if(process.exitValue()==2) return false;
            }
        } catch(InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch(IOException unavailable) {
            // Fail closed when the interpreter is unavailable.
        } finally {
            if(process!=null&&process.isAlive()) process.destroyForcibly();
        }
        throw new BusinessException(503,"Python 示例语法检查服务不可用");
    }
}
