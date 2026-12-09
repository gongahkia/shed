package shed;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Plain descriptions of an agent's tool calls for the chat transcript; null hides bookkeeping steps. */
final class ChatActivity {
    private static final Pattern SHELL=Pattern.compile("^(?:\\S*/)?(?:ba|z)?sh\\s+-l?c\\s+(['\"])(.*)\\1\\s*$",Pattern.DOTALL);
    private static final Set<String> HIDDEN=Set.of("activity","activity-state","watch","watch-state","watch-stop","follow","pause","progress","cancel","ui-wait","help");
    private ChatActivity(){}

    static String describe(String command){return describe(command,null);}
    static String describe(String command,java.nio.file.Path root){
        if(command==null)return null;
        String text=command.strip();
        var shell=SHELL.matcher(text);if(shell.matches())text=shell.group(2).strip();
        if(text.isEmpty())return null;
        List<String> words=List.of(text.split("\\s+"));
        int ctl=words.indexOf("ctl");
        if(ctl>=0&&ctl+1<words.size())return shed(words.get(ctl+1),argument(words,ctl+2,true),root);
        String program=words.getFirst().replaceAll(".*/","");
        String target=argument(words,1,false);
        return switch(program){
            case "shasum","sha256sum","openssl","true","echo","printf","cd","pwd" -> null;
            case "cat","head","tail","nl","less","bat" -> target==null?"Read a file":"Read "+shortPath(target,root);
            case "sed" -> words.contains("-i")?"Edited "+shortPath(words.getLast(),root):"Read "+shortPath(words.getLast(),root);
            case "rg","grep","ag","ack" -> "Searched the project";
            case "ls","find","tree","fd" -> "Listed files";
            case "git" -> "Ran git "+(words.size()>1?words.get(1):"");
            case "apply_patch" -> "Edited files";
            default -> "Ran "+bounded(text,60);
        };
    }

    static String tool(String name,String argument){return tool(name,argument,null);}
    static String tool(String name,String argument,java.nio.file.Path root){
        String target=argument==null||argument.isBlank()?null:shortPath(argument,root);
        return switch(name.toLowerCase(Locale.ROOT)){
            case "read","view" -> target==null?"Read a file":"Read "+target;
            case "grep","glob","search","list","ls" -> "Searched the project";
            case "webfetch","websearch" -> "Looked something up online";
            case "todowrite","todoread","task","todo" -> null;
            default -> name.isBlank()?null:"Used "+name+(target==null?"":" on "+target);
        };
    }

    /** Last two path segments, so absolute and project-relative paths read the same in a narrow sidebar. */
    static String shortPath(String path){return shortPath(path,null);}
    /** Paths inside the project are shown relative to it, so one file reads the same however the CLI named it. */
    static String shortPath(String path,java.nio.file.Path root){
        String clean=path.strip().replace('\\','/').replaceAll("^['\"]|['\"]$","");
        if(root!=null)try{var file=java.nio.file.Path.of(clean);if(file.isAbsolute()&&file.normalize().startsWith(root))clean=root.relativize(file.normalize()).toString().replace('\\','/');}catch(java.nio.file.InvalidPathException ignored){}
        while(clean.endsWith("/")&&clean.length()>1)clean=clean.substring(0,clean.length()-1);
        String[] parts=clean.split("/");
        String shown=parts.length<=2?clean:parts[parts.length-2]+"/"+parts[parts.length-1];
        return bounded(shown.startsWith("./")?shown.substring(2):shown,80);
    }

    private static String shed(String command,String target,java.nio.file.Path root){
        if(HIDDEN.contains(command))return null;
        String file=target==null?"":" "+shortPath(target,root);
        return switch(command){
            case "read","read-file","open" -> "Read"+(file.isEmpty()?" a file":file);
            case "sync" -> "Checked Shed shows"+(file.isEmpty()?" the saved file":file);
            case "propose","replace","propose-files" -> "Proposed an edit"+(file.isEmpty()?"":" to"+file);
            case "ui-targets","ui-inspect","ui-state","ui-actions" -> "Looked at the workbench";
            case "ui-run","ui-action" -> "Used a workbench action";
            case "ui-type","ui-text","ui-key" -> "Typed in the workbench";
            case "diagnostics" -> "Checked diagnostics";
            case "preview","preview-state","preview-capture" -> "Checked the preview";
            default -> "Used Shed "+command;
        };
    }
    /** First non-option word; Shed's own options always take a value, so theirs is skipped too. */
    private static String argument(List<String> words,int from,boolean optionsTakeValues){
        for(int i=from;i<words.size();i++){String w=words.get(i);if(w.startsWith("-")){if(optionsTakeValues)i++;continue;}return w.replaceAll("^['\"]|['\"]$","");}
        return null;
    }
    private static String bounded(String text,int limit){String line=text.replaceAll("\\s+"," ");return line.length()<=limit?line:line.substring(0,limit-1)+"…";}
}
