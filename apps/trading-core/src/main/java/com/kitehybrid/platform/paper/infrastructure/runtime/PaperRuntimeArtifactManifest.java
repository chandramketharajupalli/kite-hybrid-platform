package com.kitehybrid.platform.paper.infrastructure.runtime;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.regex.Pattern;

/** Build preparation only: hashes an actual runtime classpath; never starts Spring, SQL or a provider. */
public final class PaperRuntimeArtifactManifest {
    private PaperRuntimeArtifactManifest() { }
    public static void main(String[] args) throws Exception {
        if(args.length!=1 || !args[0].startsWith("--output-dir="))
            throw new IllegalArgumentException("One explicit artifact output directory required");
        var output=Path.of(args[0].substring("--output-dir=".length())).toAbsolutePath().normalize();
        if(!output.toString().replace('\\','/').contains("/target/"))
            throw new IllegalArgumentException("Artifact output must be under a build target directory");
        var classpath=System.getProperty("java.class.path","");
        if(classpath.isBlank()) throw new IllegalStateException("Runtime classpath unavailable");
        var entries=classpath.split(Pattern.quote(File.pathSeparator));
        var manifest=new StringBuilder("PaperRuntimeArtifactManifest.v1\nindex\tkind\tsha256\tpath\n");
        var paths=new ArrayList<String>();
        int index=0;
        for(String value:entries){
            var path=Path.of(value).toAbsolutePath().normalize();
            if(Files.isSymbolicLink(path)||!Files.exists(path))throw new IllegalStateException("Classpath entry unavailable");
            paths.add(path.toString());String hash;String kind;
            if(Files.isDirectory(path)){
                kind="directory";var rows=new StringBuilder();
                try(var files=Files.walk(path)){
                    for(var item:files.sorted().toList()){
                        if(Files.isSymbolicLink(item))throw new IllegalStateException("Classpath links rejected");
                        if(Files.isRegularFile(item))rows.append(path.relativize(item).toString().replace('\\','/'))
                                .append('|').append(hashFile(item)).append('\n');
                    }
                }
                hash=hash(rows.toString().getBytes(StandardCharsets.UTF_8));
            }else{kind="file";hash=hashFile(path);}
            manifest.append(index++).append('\t').append(kind).append('\t').append(hash).append('\t').append(path).append('\n');
        }
        Files.createDirectories(output);
        var actual=String.join(File.pathSeparator,paths);
        Files.writeString(output.resolve("runtime-classpath.txt"),actual,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
        Files.writeString(output.resolve("runtime-classpath-manifest.tsv"),manifest,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
        System.out.println("Runtime classpath entries: "+entries.length);
        System.out.println("Classpath SHA256: "+hash(actual.getBytes(StandardCharsets.UTF_8)));
        System.out.println("Manifest SHA256: "+hash(manifest.toString().getBytes(StandardCharsets.UTF_8)));
    }
    private static String hashFile(Path path)throws Exception{
        var digest=MessageDigest.getInstance("SHA-256");
        try(var stream=Files.newInputStream(path)){
            var buffer=new byte[65536];int size;
            while((size=stream.read(buffer))!=-1)digest.update(buffer,0,size);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
    private static String hash(byte[] bytes)throws Exception{
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
