package shed;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.text.*;
import org.commonmark.node.*;
import org.commonmark.parser.Parser;

/** Bounded selectable messages; Markdown becomes styled text, never executable HTML. */
final class AgentChatTranscript extends JTextPane {
    private record Message(String role,String text,boolean user,List<String> steps,int rendered){}
    private static final int LIMIT=98304;
    private final ArrayList<Message> messages=new ArrayList<>();
    private final Parser markdown=Parser.builder().build();
    private String liveRole,live="";
    private List<String> liveSteps=List.of();
    private boolean working;
    private int liveStart,liveMessageStart,retained;
    private Font body=new Font(Font.DIALOG,Font.PLAIN,13);
    private String codeFamily=Font.MONOSPACED;

    AgentChatTranscript(){
        setEditable(false);setName("agent.chat.transcript");setBorder(BorderFactory.createEmptyBorder(WorkbenchStyle.px(4),WorkbenchStyle.px(2),WorkbenchStyle.px(12),WorkbenchStyle.px(2)));
        setEditorKit(new StyledEditorKit(){
            private final ViewFactory standard=super.getViewFactory();
            @Override public ViewFactory getViewFactory(){return element->{
                if(AbstractDocument.ParagraphElementName.equals(element.getName()))return new ParagraphView(element){
                    @Override public void paint(Graphics g,Shape allocation){if(Boolean.TRUE.equals(getAttributes().getAttribute("chat.user"))){var box=allocation.getBounds();g.setColor(color("shed.raised",getBackground()));((Graphics2D)g).setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.fillRoundRect(box.x,box.y,box.width,box.height,WorkbenchStyle.px(8),WorkbenchStyle.px(8));}super.paint(g,allocation);}
                };
                if(AbstractDocument.ContentElementName.equals(element.getName()))return new LabelView(element){
                    // The longest unbreakable word must not set the paragraph's minimum width, or the paragraph outgrows the sidebar and clips.
                    @Override public float getMinimumSpan(int axis){return axis==X_AXIS?0:super.getMinimumSpan(axis);}
                };
                return standard.create(element);
            };}
        });
    }
    /** Always wrap to the sidebar: a long path or URL breaks across lines instead of widening the transcript. */
    @Override public boolean getScrollableTracksViewportWidth(){return true;}
    void user(String text){int start=getDocument().getLength();message("You",text,true,List.of());messages.add(new Message("You",text,true,List.of(),getDocument().getLength()-start));retained+=text.length();trim();}
    void beginReply(String role){liveRole=role;live="";liveSteps=List.of();liveMessageStart=getDocument().getLength();header(role,false);liveStart=getDocument().getLength();liveBody();}
    void updateReply(String text){updateReply(liveSteps,text);}
    /** Steps are the agent's tool calls so far; until it has any, a quiet "Working…" line shows the turn is alive. */
    void updateReply(List<String> steps,String text){
        if(liveRole==null||live.equals(text)&&liveSteps.equals(steps))return;
        try{
            if(!working&&liveSteps.equals(steps)&&text.startsWith(live))insert(text.substring(live.length()),attributes(false,false));
            else{getDocument().remove(liveStart,getDocument().getLength()-liveStart);liveSteps=List.copyOf(steps);live=text;liveBody();return;}
            live=text;
        }catch(BadLocationException failure){throw new IllegalStateException(failure);}
    }
    private void liveBody(){working=live.isEmpty()&&liveSteps.isEmpty();if(working){var style=muted();StyleConstants.setItalic(style,true);insert("Working…",style);}else{steps(liveSteps);insert(live,attributes(false,false));}}
    void finishReply(){if(liveRole==null)return;try{getDocument().remove(liveMessageStart,getDocument().getLength()-liveMessageStart);}catch(BadLocationException failure){throw new IllegalStateException(failure);}if(!live.isEmpty()||!liveSteps.isEmpty()){int start=getDocument().getLength();message(liveRole,live,false,liveSteps);messages.add(new Message(liveRole,live,false,liveSteps,getDocument().getLength()-start));retained+=live.length()+liveSteps.stream().mapToInt(String::length).sum();}liveRole=null;live="";liveSteps=List.of();working=false;trim();}
    void clearMessages(){messages.clear();retained=0;liveRole=null;live="";liveSteps=List.of();working=false;setText("");}
    void appearance(Font font){body=font;setFont(font);rebuild();}
    void appearance(Font font,Font code){codeFamily=BundledEditorFont.familyForLookup(code);appearance(font);}
    private void trim(){while((retained>LIMIT||messages.size()>128)&&!messages.isEmpty()){var first=messages.removeFirst();retained-=first.text().length()+first.steps().stream().mapToInt(String::length).sum();try{getDocument().remove(0,first.rendered());}catch(BadLocationException failure){throw new IllegalStateException(failure);}}}
    private static Color color(String key,Color fallback){var value=UIManager.getColor(key);return value==null?fallback:value;}
    private SimpleAttributeSet attributes(boolean bold,boolean code){
        var a=new SimpleAttributeSet();StyleConstants.setFontFamily(a,code?codeFamily:body.getFamily());StyleConstants.setFontSize(a,body.getSize());StyleConstants.setBold(a,bold);StyleConstants.setForeground(a,getForeground());
        if(code)StyleConstants.setBackground(a,color("shed.raised",getBackground()));return a;
    }
    private void insert(String text,AttributeSet style){try{getStyledDocument().insertString(getDocument().getLength(),text,style);}catch(BadLocationException failure){throw new IllegalStateException(failure);}}
    private void header(String role,boolean user){int start=getDocument().getLength();var style=attributes(true,false);StyleConstants.setForeground(style,color("shed.muted",getForeground()));StyleConstants.setFontSize(style,Math.max(9,body.getSize()-1));insert(role+"\n",style);block(start,false,WorkbenchStyle.px(10),WorkbenchStyle.px(3));}
    private void block(int start,boolean user,float before,float after){var p=new SimpleAttributeSet();p.addAttribute("chat.user",user);StyleConstants.setSpaceAbove(p,before);StyleConstants.setSpaceBelow(p,after);StyleConstants.setLeftIndent(p,user?WorkbenchStyle.px(10):0);StyleConstants.setRightIndent(p,user?WorkbenchStyle.px(10):0);StyleConstants.setLineSpacing(p,.12f);getStyledDocument().setParagraphAttributes(start,getDocument().getLength()-start,p,false);}
    private void rebuild(){
        String role=liveRole,current=live;int dot=getCaretPosition(),mark=getCaret().getMark();setText("");
        for(int i=0;i<messages.size();i++){var m=messages.get(i);int start=getDocument().getLength();message(m.role(),m.text(),m.user(),m.steps());messages.set(i,new Message(m.role(),m.text(),m.user(),m.steps(),getDocument().getLength()-start));}
        if(role!=null){liveMessageStart=getDocument().getLength();header(role,false);liveStart=getDocument().getLength();live=current;liveBody();}
        int length=getDocument().getLength();getCaret().setDot(Math.min(mark,length));getCaret().moveDot(Math.min(dot,length));
    }
    private SimpleAttributeSet muted(){var style=attributes(false,false);StyleConstants.setForeground(style,color("shed.muted",getForeground()));StyleConstants.setFontSize(style,Math.max(9,body.getSize()-1));return style;}
    /** One quiet line per step, ticked, so the reply stays the focus. */
    private void steps(List<String> steps){if(steps.isEmpty())return;int start=getDocument().getLength();var style=muted();for(var step:steps)insert("\u2713 "+step+"\n",style);block(start,false,0,WorkbenchStyle.px(6));}
    private void message(String role,String text,boolean user,List<String> steps){header(role,user);steps(steps);int start=getDocument().getLength();if(user){insert(text+"\n",attributes(false,false));block(start,true,WorkbenchStyle.px(6),WorkbenchStyle.px(14));}else{formatted(text);insert("\n",attributes(false,false));block(start,false,0,WorkbenchStyle.px(10));}}
    private void formatted(String text){
        markdown.parse(text).accept(new AbstractVisitor(){
            int bold,italic,depth;
            @Override protected void visitChildren(Node parent){if(depth>=32){insert("[Nested content omitted]",attributes(false,false));return;}depth++;try{super.visitChildren(parent);}finally{depth--;}}
            private SimpleAttributeSet style(boolean code){var a=attributes(bold>0,code);StyleConstants.setItalic(a,italic>0);return a;}
            @Override public void visit(Text n){insert(n.getLiteral(),style(false));}
            @Override public void visit(SoftLineBreak n){insert(" ",style(false));}
            @Override public void visit(HardLineBreak n){insert("\n",style(false));}
            @Override public void visit(Paragraph n){visitChildren(n);insert("\n",style(false));}
            @Override public void visit(StrongEmphasis n){bold++;visitChildren(n);bold--;}
            @Override public void visit(Emphasis n){italic++;visitChildren(n);italic--;}
            @Override public void visit(Code n){insert(n.getLiteral(),style(true));}
            @Override public void visit(Heading n){bold++;visitChildren(n);bold--;insert("\n\n",style(false));}
            @Override public void visit(FencedCodeBlock n){if(!n.getInfo().isBlank())insert(n.getInfo()+"\n",attributes(true,false));insert(n.getLiteral()+"\n",style(true));}
            @Override public void visit(IndentedCodeBlock n){insert(n.getLiteral()+"\n",style(true));}
            @Override public void visit(ListItem n){insert("• ",style(false));visitChildren(n);}
            @Override public void visit(Link n){visitChildren(n);insert(" ("+n.getDestination()+")",style(false));}
            @Override public void visit(org.commonmark.node.Image n){insert("[Image: ",style(false));visitChildren(n);insert("]",style(false));}
            @Override public void visit(HtmlInline n){insert(n.getLiteral(),style(true));}
            @Override public void visit(HtmlBlock n){insert(n.getLiteral()+"\n",style(true));}
        });
    }
}
