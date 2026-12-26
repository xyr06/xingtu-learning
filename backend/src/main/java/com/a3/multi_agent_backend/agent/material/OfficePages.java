package com.a3.multi_agent_backend.agent.material;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Untrusted Office documents only cross the isolated renderer boundary via stdin/stdout. */
@Component
final class OfficePages {
    static final Set<String> EXT=Set.of("doc","docx","ppt","pptx","xls","xlsx");
    private final String image;
    private final Semaphore slots=new Semaphore(2);
    OfficePages(@Value("${agent.material.office-image:}") String image) {this.image=image;}
    boolean configured() {return image.matches("[a-z0-9./_-]+(?:[:][a-zA-Z0-9._-]+|@sha256:[a-f0-9]{64})");}

    static void validate(Path path,String ext) throws IOException {
        if(!EXT.contains(ext)) throw new IOException();
        if(!ext.endsWith("x")) {
            try(var in=Files.newInputStream(path)) {
                if(!HexFormat.of().formatHex(in.readNBytes(8)).equals("d0cf11e0a1b11ae1")) throw new IOException();
            }
            return;
        }
        String part=switch(ext) {
            case "docx" -> "word/document.xml";
            case "pptx" -> "ppt/presentation.xml";
            default -> "xl/workbook.xml";
        };
        try(var zip=new ZipFile(path.toFile())) {
            if(zip.getEntry(part)==null||zip.getEntry("[Content_Types].xml")==null||zip.size()>5000)
                throw new IOException();
            long total=0;
            for(var file:Collections.list(zip.entries())) {
                long size=file.getSize();
                if(size<0||size>32000000||(total+=size)>100000000)
                    throw new MaterialException(MaterialFailure.FILE_TOO_LARGE);
                if(file.getName().toLowerCase(Locale.ROOT).endsWith("vbaproject.bin"))
                    throw new MaterialException(MaterialFailure.UNSUPPORTED_TYPE);
            }
        }
    }

    List<String> command(String ext) {
        if(!configured()||!EXT.contains(ext)) throw new MaterialException(MaterialFailure.RENDER_REQUIRED);
        return List.of("docker","run","--pull=never","--rm","-i","--network=none","--read-only",
                "--cap-drop=ALL","--security-opt=no-new-privileges","--user=65534:65534","--memory=768m",
                "--memory-swap=768m","--cpus=1","--pids-limit=96","--tmpfs=/tmp:rw,noexec,nosuid,size=384m",
                "--env=HOME=/tmp","--entrypoint=/bin/sh",image,"-ec","""
                umask 077
                mkdir /tmp/user
                printf '%s' '<oor:items xmlns:oor="http://openoffice.org/2001/registry"><item oor:path="/org.openoffice.Office.Common/Security/Scripting"><prop oor:name="MacroSecurityLevel" oor:op="fuse"><value>3</value></prop></item></oor:items>' > /tmp/user/registrymodifications.xcu
                cat > "/tmp/source.$1"
                timeout -k 3 60 libreoffice -env:UserInstallation=file:///tmp --headless --norestore --nodefault --convert-to pdf --outdir /tmp "/tmp/source.$1" >/dev/null
                cat /tmp/source.pdf
                ""","renderer",ext);
    }

    PDDocument convert(Path file,String ext) throws IOException {
        validate(file,ext);
        if(!slots.tryAcquire()) throw new MaterialException(MaterialFailure.RENDER_REQUIRED);
        try {
            Process child;
            try {
                child=new ProcessBuilder(command(ext)).redirectInput(file.toFile())
                        .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            } catch(IOException ex) {throw new MaterialException(MaterialFailure.RENDER_REQUIRED,ex);}
            var output=new FutureTask<byte[]>(()->{
                try(var stream=child.getInputStream()) {return stream.readNBytes(50000001);}
            });
            var thread=new Thread(output,"office-output");
            thread.setDaemon(true);
            thread.start();
            try {
                byte[] pdf=output.get(75,TimeUnit.SECONDS);
                if(pdf.length>50000000) throw new MaterialException(MaterialFailure.FILE_TOO_LARGE);
                if(!child.waitFor(3,TimeUnit.SECONDS)||child.exitValue()!=0||pdf.length==0)
                    throw new MaterialException(MaterialFailure.RENDER_REQUIRED);
                return Loader.loadPDF(pdf);
            } catch(InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new MaterialException(MaterialFailure.INTERRUPTED,ex);
            } catch(TimeoutException|ExecutionException ex) {
                throw new MaterialException(MaterialFailure.RENDER_REQUIRED,ex);
            } finally {
                if(child.isAlive()) child.destroyForcibly();
                output.cancel(true);
            }
        } finally {slots.release();}
    }
}
