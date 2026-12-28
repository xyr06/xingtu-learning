package com.a3.multi_agent_backend.agent.material;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Stable visual pagination for literal UTF-8 text. Never evaluate Markdown or fetch linked content. */
final class TextPages {
    static final Set<String> EXT=Set.of("txt","md","markdown");
    private static final int ROWS=46,WIDTH=1500,HEIGHT=2000;
    private static final Font FONT=new Font(Font.SANS_SERIF,Font.PLAIN,28);
    private final List<String> lines=new ArrayList<>();

    TextPages(Path file,int limit) throws IOException {
        if(Files.size(file)>1200000) throw new MaterialException(MaterialFailure.TEXT_TOO_LONG);
        String content=Files.readString(file);
        if(content.length()>300000) throw new MaterialException(MaterialFailure.TEXT_TOO_LONG);
        if(content.indexOf('\0')>=0) throw new IOException();
        if(content.isBlank()) throw new MaterialException(MaterialFailure.NO_TEXT_FOUND);
        var probe=new BufferedImage(1,1,BufferedImage.TYPE_INT_RGB).createGraphics();
        try {
            var metrics=probe.getFontMetrics(FONT);
            for(var line:content.lines().toList()) {
                int start=0,width=0;
                line=line.replace("\t","    ");
                for(int i=0;i<line.length();) {
                    int code=line.codePointAt(i);
                    int advance=metrics.charWidth(code);
                    if(width+advance>WIDTH-140) {
                        lines.add(line.substring(start,i));
                        start=i;
                        width=0;
                    }
                    width+=advance;
                    i+=Character.charCount(code);
                }
                lines.add(line.substring(start));
                if(count()>limit) throw new MaterialException(MaterialFailure.PAGE_LIMIT);
            }
        } finally {probe.dispose();}
    }

    int count() {return (lines.size()+ROWS-1)/ROWS;}

    boolean matches(int page,String transcription) {
        int start=(page-1)*ROWS;
        String literal=String.join("",lines.subList(start,Math.min(start+ROWS,lines.size())));
        // Line wrapping is introduced by rendering. Never normalize away a sign, name or digit.
        return literal.replaceAll("\\s+","").equals(transcription.replaceAll("\\s+",""));
    }

    BufferedImage render(int page) throws IOException {
        if(page<1||page>count()) throw new IOException();
        var image=new BufferedImage(WIDTH,HEIGHT,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0,0,WIDTH,HEIGHT);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setFont(FONT);
            g.setColor(Color.BLACK);
            for(int i=0,start=(page-1)*ROWS;i<ROWS&&start+i<lines.size();i++)
                g.drawString(lines.get(start+i),70,90+i*40);
            return image;
        } finally {g.dispose();}
    }
}
