package com.a3.multi_agent_backend.agent.material;

import java.io.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import com.a3.multi_agent_backend.agent.AgentModelClients;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

@org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="XINGTU_LIVE",matches="true")
class LivePageOcrTest {
    @Test void syntheticSigns() throws Exception {
        var json=new com.fasterxml.jackson.databind.ObjectMapper();
        var client=new AgentModelClients(json,"","","","auto",System.getenv("MATERIAL_AGENT_BASE_URL"),
                System.getenv("MATERIAL_AGENT_API_KEY"),System.getenv("MATERIAL_AGENT_MODEL"),"true");
        var image=new java.awt.image.BufferedImage(800,360,1);
        var g=image.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0,0,800,360);
        g.setColor(java.awt.Color.BLACK);
        g.setFont(new java.awt.Font("Monospaced",0,36));
        g.drawString("Factor   Estimate",40,60);
        g.drawString("U        -8013.652",40,150);
        g.drawString("W         3.214890",40,240);
        g.dispose();
        var bytes=new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(image,"png",bytes);
        var r=new PageOcr(client).read(bytes.toByteArray());
        json.writeValue(new File("target/live-page.json"),r);
        assertTrue(r.get("regions").toString().replace("−","-").contains("-8013.652"));
        assertTrue(r.get("regions").toString().contains("3.214890"));
        assertFalse(r.get("reviewRequired").asBoolean());
        var mask=image.createGraphics();
        mask.setColor(java.awt.Color.BLACK);
        mask.fillRect(270,109,116,53);
        mask.dispose();
        bytes.reset();
        javax.imageio.ImageIO.write(image,"png",bytes);
        var obscured=new PageOcr(client).read(bytes.toByteArray());
        json.writeValue(new File("target/live-page-masked.json"),obscured);
        assertTrue(obscured.path("reviewRequired").asBoolean(),"遮挡数值不能发布");
    }
}
