package shed;

import java.lang.management.ManagementFactory;
import java.lang.reflect.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Explicit allocation/model controls, independently compiled against either JAR. */
public final class SourceOptimizationProbe {
    private static Object held;
    private static final java.lang.management.ThreadMXBean threads=ManagementFactory.getThreadMXBean();
    private static long allocated(){return threads instanceof com.sun.management.ThreadMXBean bean&&bean.isThreadAllocatedMemorySupported()?bean.getThreadAllocatedBytes(Thread.currentThread().threadId()):-1;}
    private static void settle()throws Exception{System.gc();Thread.sleep(40);System.gc();Thread.sleep(40);}
    private static long heap(){return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();}
    private static Map<String,Object> sample(String name,java.util.concurrent.Callable<Object> operation)throws Exception{
        held=null;settle();long used=heap(),bytes=allocated(),start=System.nanoTime();held=operation.call();double ms=(System.nanoTime()-start)/1e6;long after=allocated();settle();
        var row=new LinkedHashMap<String,Object>();row.put("operation",name);row.put("ms",ms);row.put("allocated_bytes",bytes<0?null:after-bytes);row.put("retained_heap_delta",heap()-used);return row;
    }
    @SuppressWarnings("unchecked") public static void main(String[] args)throws Exception{
        Path work=Path.of(args[0]);int samples=args.length>1?Integer.parseInt(args[1]):5;var rows=new ArrayList<Map<String,Object>>();
        var checks=new LinkedHashMap<String,Object>();
        String ascii="class Widget { String value = \"text\"; int count = 42; } // comment\n";
        // warm the model/JDK paths before recording allocations
        Path warm=Files.writeString(work.resolve("warm.java"),ascii.repeat(1000));new FileBuffer(warm.toFile());
        for(var variant:List.of("ascii","unicode","crlf"))for(int mib:new int[]{1,10}){
            String line=variant.equals("unicode")?ascii.replace("text","α😀 café"):variant.equals("crlf")?ascii.replace("\n","\r\n"):ascii;
            String source=line.repeat(Math.max(1,mib*1024*1024/line.length()));Path file=Files.writeString(work.resolve(variant+mib+".java"),source);
            for(int i=0;i<samples;i++){
                var row=sample("load-"+variant+"-"+mib,()->new FileBuffer(file.toFile()));row.put("sample",i);row.put("file_bytes",Files.size(file));
                var buffer=(FileBuffer)held;if(buffer.isLargeFile()||!buffer.getContent().equals(source.replace("\r\n","\n")))throw new AssertionError("model changed");rows.add(row);
            }
        }
        for(var variant:List.of("repeated","diverse")){
            String source=variant.equals("repeated")?"int repeatedValue = otherValue;\n".repeat(250000):java.util.stream.IntStream.range(0,150000).mapToObj(i->"variable"+i+" repeated ").collect(java.util.stream.Collectors.joining());
            var index=new OpenBufferCompletionIndex();index.build(source);
            for(int i=0;i<samples;i++){
                var row=sample("completion-"+variant,()->index.build(source));var words=(Map<String,OpenBufferCompletionIndex.WordStats>)held;row.put("sample",i);row.put("words",words.size());row.put("checksum",words.hashCode());rows.add(row);
            }
        }
        var text=VersionedTextSnapshot.of(ascii.repeat(150000));var grammar=new GrammarHighlightService();Object cache=null;Method bind=null,highlight=null,changed=null;
        try{
            Class<?> type=Class.forName("shed.GrammarHighlightService$LexicalCache");var constructor=type.getDeclaredConstructor(FileType.class);constructor.setAccessible(true);cache=constructor.newInstance(FileType.JAVA);
            bind=type.getDeclaredMethod("bind",VersionedTextSnapshot.class);bind.setAccessible(true);changed=type.getDeclaredMethod("changed",VersionedTextSnapshot.class,VersionedTextSnapshot.class,int.class,int.class);changed.setAccessible(true);
            highlight=GrammarHighlightService.class.getDeclaredMethod("highlightCached",VersionedTextSnapshot.class,int.class,int.class,type,long.class,BooleanSupplier.class);highlight.setAccessible(true);
        }catch(ClassNotFoundException missing){checks.put("checkpoint_api",false);}
        checks.put("checkpoint_api",cache!=null);
        for(var phase:List.of("cold-deep","warm-deep","after-prefix-edit")){
            if(phase.equals("after-prefix-edit")){var next=text.replace(0,0,"// inserted\n");if(cache!=null)changed.invoke(cache,text,next,0,0);text=next;}
            for(int i=0;i<(phase.equals("cold-deep")?1:samples);i++){
                final var snapshot=text;final var state=cache;final var method=highlight;final long generation=cache==null?0:(long)bind.invoke(cache,text);
                int start=text.length()-4096,end=text.length();long bytes=allocated(),begin=System.nanoTime();List<GrammarHighlightService.Token> tokens;
                var row=new LinkedHashMap<String,Object>();
                if(cache!=null){Object result=method.invoke(grammar,snapshot,start,end,state,generation,(BooleanSupplier)()->false);var getter=result.getClass().getDeclaredMethod("tokens");getter.setAccessible(true);tokens=(List<GrammarHighlightService.Token>)getter.invoke(result);
                    for(String name:List.of("scannedCharacters","readCharacters","checkpoints")){var accessor=result.getClass().getDeclaredMethod(name);accessor.setAccessible(true);row.put(name,accessor.invoke(result));}
                }else tokens=grammar.highlightViewport(text.substring(0,text.length()),FileType.JAVA,start,end);
                row.put("operation",phase);row.put("sample",i);row.put("ms",(System.nanoTime()-begin)/1e6);long after=allocated();row.put("allocated_bytes",bytes<0?null:after-bytes);
                if(!tokens.equals(grammar.highlightViewport(text.text(),FileType.JAVA,start,end)))throw new AssertionError("cached lexer differs");rows.add(row);
            }
        }
        for(var encoding:List.of(StandardCharsets.UTF_8,StandardCharsets.UTF_16LE,StandardCharsets.UTF_16BE))
            for(String value:List.of("ascii\r\nline\r\n", "α😀\rline\n")){
                byte[] bytes=TextFileCodec.encodeRaw(value,encoding.name(),true);Path file=Files.write(work.resolve("encoding.txt"),bytes);var buffer=new FileBuffer(file.toFile());buffer.save();
                if(!Arrays.equals(bytes,Files.readAllBytes(file)))throw new AssertionError("encoding/save bytes changed: "+encoding);
            }
        checks.put("encoding_save_roundtrips",true);
        checks.put("java",System.getProperty("java.runtime.version"));checks.put("os",System.getProperty("os.name"));checks.put("arch",System.getProperty("os.arch"));checks.put("samples",samples);
        System.out.println(MiniJson.stringify(Map.of("checks",checks,"samples",rows)));
    }
}
