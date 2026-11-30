package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Synthetic source/model controls only; no native windows, processes or network. */
class SourceOptimizationTest {
    @TempDir Path root;

    @Test void loadingPreservesEncodingNewlinesBytesAndLineCounts()throws Exception{
        for(String value:List.of("", "ascii\n", "a\r\nb\r\n", "a\rb\n", "é α 😀\r\n")){
            for(Charset charset:List.of(StandardCharsets.UTF_8,StandardCharsets.UTF_16LE,StandardCharsets.UTF_16BE)){
                byte[] bytes=TextFileCodec.encodeRaw(value,charset.name(),true);
                Path file=Files.write(root.resolve("source.txt"),bytes);var buffer=new FileBuffer(file.toFile());
                String normalized=value.replace("\r\n","\n").replace('\r','\n');assertEquals(normalized,buffer.getContent());
                assertEquals(normalized.isEmpty()?0:normalized.split("\n",-1).length,buffer.getLineCount());
                buffer.save();assertArrayEquals(bytes,Files.readAllBytes(file));
            }
        }
        byte[] malformed={(byte)0xc3,0x28};assertEquals("ISO-8859-1",TextFileCodec.decode(malformed,true).encoding());
        assertThrows(CharacterCodingException.class,()->TextFileCodec.decode(malformed,false));
        for(String value:List.of("", "one", "one\n", "\n\n", "α\n😀")){
            var buffer=FileBuffer.createScratch("count",value);assertEquals(value.isEmpty()?0:value.split("\n",-1).length,buffer.getLineCount());
        }
    }

    @Test void flatSnapshotReusePreservesRevisionAndExternalDocumentReconciliation()throws Exception{
        String original = new String("source α😀\n".repeat(2000));var snapshot=VersionedTextSnapshot.of(original);
        assertSame(original,snapshot.text());var edited=snapshot.replace(0,6,"changed");assertEquals(original,snapshot.text());
        assertEquals("changed"+original.substring(6),edited.text());
        var buffer=FileBuffer.createScratch("source",original);buffer.getDocument().insertString(0,"outside ",null);
        assertEquals("outside "+original,buffer.getFullContent());assertEquals(buffer.getFullContent(),buffer.textSnapshot().text());
    }

    @Test void completionBuildMatchesOriginalCountsOffsetsAndDiverseFallback(){
        var random=new Random(4729);StringBuilder source=new StringBuilder();
        for(int i=0;i<30000;i++)source.append(i<12000?"word"+i:List.of("repeat","αβ","_private","123","repeat").get(random.nextInt(5))).append(i%3==0?'\n':' ');
        assertEquals(originalWords(source.toString()),new OpenBufferCompletionIndex().build(source.toString()));
        assertEquals(originalWords("repeat ".repeat(100000)),new OpenBufferCompletionIndex().build("repeat ".repeat(100000)));
        Thread.currentThread().interrupt();try{assertTrue(new OpenBufferCompletionIndex().build("word").isEmpty());}finally{Thread.interrupted();}
    }
    private static Map<String,OpenBufferCompletionIndex.WordStats> originalWords(String source){
        var result=new HashMap<String,OpenBufferCompletionIndex.WordStats>();int start=-1;
        for(int i=0;i<=source.length();i++){
            char c=i<source.length()?source.charAt(i):'\0';
            if(Character.isLetterOrDigit(c)||c=='_'){if(start<0)start=i;}
            else if(start>=0){if(Character.isLetter(source.charAt(start))||source.charAt(start)=='_'){
                String word=source.substring(start,i);var old=result.get(word);result.put(word,new OpenBufferCompletionIndex.WordStats(old==null?1:old.count()+1,start));
            }start=-1;}
        }return result;
    }

    private final GrammarHighlightService grammar=new GrammarHighlightService();
    private GrammarHighlightService.LexicalResult compare(VersionedTextSnapshot source,FileType type,int start,int end,GrammarHighlightService.LexicalCache cache){
        var result=grammar.highlightCached(source,start,end,cache,cache.bind(source),()->false);assertNotNull(result);
        int first=source.lineStartOffset(source.positionAt(start).line()),last=source.lineEndOffset(source.positionAt(end).line());
        var expected=grammar.highlightSnapshot(source.text(),type).stream().filter(t->t.start()>=first&&t.end()<=last).toList();
        assertEquals(expected,result.tokens(),type.toString());assertTrue(cache.checkpointCount()<=GrammarHighlightService.LexicalCache.MAX_CHECKPOINTS);return result;
    }
    @Test void codeCheckpointsMatchFullLexingAfterEditsUndoRedoAndCancellation(){
        String[] fragments={"/* open\n","*/ class X {}\n","'''\n","\"\"\"\n","// line\n","# note\n","const x = `str`;\n","α😀 value = 123;\n","'str'\n","\n"};
        for(var type:FileType.values()){
            if(type==FileType.HTML||type==FileType.MARKDOWN)continue;
            var cache=new GrammarHighlightService.LexicalCache(type);var text=VersionedTextSnapshot.of(String.join("",fragments).repeat(25));var random=new Random(821);
            for(int n=0;n<60;n++){
                int offset=random.nextInt(text.length()+1),removed=Math.min(random.nextInt(20),text.length()-offset);String added=fragments[random.nextInt(fragments.length)];
                var next=text.replace(offset,removed,added);cache.changed(text,next,offset,removed);
                if(n%7==0){var again=next.replace(0,0,"\n");cache.changed(next,again,0,0);next=again;}
                int at=random.nextInt(next.length()+1);compare(next,type,at,Math.min(next.length(),at+200),cache);
                if(n%13==0){compare(text,type,0,text.length(),cache);compare(next,type,0,next.length(),cache);}
                text=next;
            }
            long generation=cache.bind(text);int count=cache.checkpointCount();
            assertNull(grammar.highlightCached(text,0,text.length(),cache,generation,()->true));assertEquals(count,cache.checkpointCount());
            var updated=text.replace(0,0,"/*\n");cache.changed(text,updated,0,0);
            assertNull(grammar.highlightCached(text,0,text.length(),cache,generation,()->false));
        }
    }
    @Test void codeLongLinesAndChunkBoundariesKeepFullScanSemantics(){
        for(var type:List.of(FileType.JAVA,FileType.PYTHON,FileType.JAVASCRIPT)){
            var text=VersionedTextSnapshot.of("/*"+"α😀".repeat(20000)+"*/\nclass X { String value = \"text\"; }\n");
            var cache=new GrammarHighlightService.LexicalCache(type);
            compare(text,type,text.length()-40,text.length(),cache);
            var next=text.replace(0,0,"// added\n");cache.changed(text,next,0,0);
            compare(next,type,next.length()-40,next.length(),cache);
        }
    }

    @Test void warmDeepRequestsReuseCheckpointsAndUnclosedEditsInvalidateSuffix(){
        var text=VersionedTextSnapshot.of("int value = 42; // line\n".repeat(10000));var cache=new GrammarHighlightService.LexicalCache(FileType.JAVA);
        compare(text,FileType.JAVA,text.length()-100,text.length(),cache);
        var warm=compare(text,FileType.JAVA,text.length()-100,text.length(),cache);assertTrue(warm.scannedCharacters()<1000);
        var edited=text.replace(0,0,"// note\n");cache.changed(text,edited,0,0);
        var ordinary=compare(edited,FileType.JAVA,edited.length()-100,edited.length(),cache);assertTrue(ordinary.scannedCharacters()<10000);
        var open=edited.replace(0,0,"/*\n");cache.changed(edited,open,0,0);
        assertTrue(compare(open,FileType.JAVA,open.length()-100,open.length(),cache).scannedCharacters()>=edited.length());
    }
}
