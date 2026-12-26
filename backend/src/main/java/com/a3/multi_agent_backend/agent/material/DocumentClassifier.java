package com.a3.multi_agent_backend.agent.material;

import java.io.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/** Only simple visible text in reading order is eligible. All forms and unknown drawing operators force OCR. */
final class DocumentClassifier {
    private static final Set<String> TEXT=Set.of("BT","ET","Tf","Td","TD","T*","TL","Tj","TJ","'","Tw","Tc","Tm","q","Q");
    static boolean nativeText(PDDocument document) throws IOException {
        if(document.isEncrypted() || document.getDocumentCatalog().getAcroForm()!=null) return false;
        var stripper=new PDFTextStripper() {
            boolean reliable=true;
            float x,y;
            @Override protected void startPage(PDPage page) throws IOException {
                x=y=-1;
                super.startPage(page);
            }
            @Override protected void processTextPosition(TextPosition t) {
                if(t.getFont() instanceof PDType3Font || t.getDir()!=0 || t.getUnicode()==null ||
                        t.getUnicode().contains("\uFFFD") || t.getY()<y-0.5 || Math.abs(t.getY()-y)<0.5 && t.getX()<x
                        || t.getX()<0 || t.getY()<0 || t.getX()>t.getPageWidth() || t.getY()>t.getPageHeight()) reliable=false;
                x=t.getX();
                y=t.getY();
                super.processTextPosition(t);
            }
        };
        for(var p:document.getPages()) {
            if(p.getRotation()!=0 || !p.getAnnotations().isEmpty()) return false;
            var parser=new PDFStreamParser(p);
            try {
                Object token;
                while((token=parser.parseNextToken())!=null) {
                    if(token instanceof Operator op && !TEXT.contains(op.getName())) return false;
                }
            } finally {parser.close();}
        }
        var text=stripper.getText(document);
        return stripper.reliable && !text.isBlank() && text.codePoints().noneMatch(c->Character.getType(c)==Character.PRIVATE_USE);
    }
}
