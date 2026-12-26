package com.a3.multi_agent_backend.agent.v2;

import java.nio.file.*;
import java.util.*;

class Replay {
    public static void main(String[] args) throws Exception {
        for(String file:args) {
            var rows=Files.readAllLines(Path.of(file));
            Set<String> taught=LessonChecks.examples(rows.get(0));
            for(int i=1;i<rows.size();i++){
                Set<String> found=LessonChecks.examples(rows.get(i));
                var overlap=new HashSet<>(found);
                overlap.retainAll(taught);
                System.out.println(file+" item="+i+" operands="+found+" duplicates="+overlap);
            }
        }
    }
}
