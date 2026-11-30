package shed;

import java.nio.file.*;
import java.util.*;

/** Explicit model/lexer benchmark; no GUI, server, model or shell execution. */
public final class LargeSourcePerformanceProbe {
    private static double ms(long start){return (System.nanoTime()-start)/1e6;}
    public static void main(String[] args)throws Exception{
        Path directory=Path.of(args[0]);var rows=new ArrayList<Map<String,Object>>();
        for(int mib:new int[]{1,10,50,100}){
            Path file=directory.resolve("source-"+mib+".java");String line="public class Widget { String value = \"hello\"; /* comment */ int count = 42; }\n";
            if(!Files.exists(file))try(var writer=Files.newBufferedWriter(file)){for(int n=0;n<(mib*1024L*1024)/line.length();n++)writer.write(line);}
            for(int sample=0;sample<3;sample++){
                long start=System.nanoTime();var buffer=new FileBuffer(file.toFile());double open=ms(start);
                var row=new LinkedHashMap<String,Object>();row.put("mib",mib);row.put("sample",sample);row.put("bytes",Files.size(file));row.put("open_ms",open);row.put("large_mode",buffer.isLargeFile());row.put("display_characters",buffer.getContent().length());
                if(mib<=10){
                    String text=buffer.getContent();var lexer=new GrammarHighlightService();
                    for(int part:new int[]{0,50,99}){int offset=(int)((long)text.length()*part/100);start=System.nanoTime();var tokens=lexer.highlightViewport(text,FileType.JAVA,offset,Math.min(text.length(),offset+4096));row.put("syntax_"+part+"_ms",ms(start));if(tokens.isEmpty())throw new AssertionError("missing syntax");}
                }
                rows.add(row);
            }
        }
        var checks=new LinkedHashMap<String,Object>();
        for(var type:FileType.values()){
            String source=String.join(" ",new SyntaxHighlightService().keywordsFor(type))+"\n/* comment\n continued */ value = \"string\"; 123\n";
            var grammar=new GrammarHighlightService();var full=grammar.highlightSnapshot(source,type);checks.put(type.name(),full.toString());
            for(int offset:new int[]{0,source.length()/2}){
                int start=offset,end=Math.min(source.length(),offset+24);
                var viewport=grammar.highlightViewport(source,type,start,end).stream().filter(t->t.end()>start&&t.start()<end).toList();
                var expected=full.stream().filter(t->t.end()>start&&t.start()<end).toList();
                if(!viewport.equals(expected))throw new AssertionError("viewport inconsistency: "+type);
            }
        }
        System.out.println(MiniJson.stringify(Map.of("loads",rows,"grammar_oracle",checks)));
    }
}
