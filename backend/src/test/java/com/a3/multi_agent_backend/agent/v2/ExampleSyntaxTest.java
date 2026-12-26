package com.a3.multi_agent_backend.agent.v2;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExampleSyntaxTest {
    @Test void compareBeforeConverting() {
        var values=ExampleSyntax.scalarSemantics();
        assertTrue(values.get(0).get("isNone").booleanValue());
        assertFalse(values.get(2).get("truthy").booleanValue());
        assertTrue(values.get(2).get("equalsNumericZero").booleanValue());
        assertEquals("'0'",values.get(6).get("pythonLiteral").asText());
        assertTrue(values.get(6).get("truthy").booleanValue());
        assertFalse(values.get(6).get("equalsNumericZero").booleanValue());
    }

    @Test void parsesWithoutRunning() {
        String fn="def clean(xs):\n    return xs\n";
        assertTrue(ExampleSyntax.validPython(fn+"raise RuntimeError()\nassert clean([0]) == [0]"));
        assertFalse(ExampleSyntax.validPython(fn+"assert ok := clean([]) == []"));
        assertFalse(ExampleSyntax.validPython(fn));
        assertFalse(ExampleSyntax.validPython("assert True"));
        assertFalse(ExampleSyntax.validPython(fn+"assert True"+" ".repeat(4000)));
    }
}
