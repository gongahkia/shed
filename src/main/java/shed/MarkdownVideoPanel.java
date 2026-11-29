package shed;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.*;

/** Stable media bounds, immediate controls and a single coalesced UI update under decode load. */
final class MarkdownVideoPanel extends JPanel implements AutoCloseable {
    private final VideoPlayer player;
    private final JButton play=new JButton("Load video"),cancel=new JButton("Cancel"),mute=new JButton("Unmute"),external=new JButton("Open externally");
    private final JSlider seek=new JSlider(0,1000,0);
    private final JLabel status=new JLabel("Video loads when you press play"),time=new JLabel("0:00 / 0:00");
    private final JProgressBar progress=new JProgressBar();
    private final AtomicBoolean queued=new AtomicBoolean();
    private volatile VideoPlayer.Snapshot snapshot;
    private volatile BufferedImage frame;
    private final JPanel canvas;
    private boolean updating,closed,wasShowing;
    private VideoPlayer.State shownState;
    private BufferedImage shownFrame;
    MarkdownVideoPanel(String source,File document,java.util.function.BooleanSupplier remoteAllowed,boolean muted,java.util.function.Consumer<String> open,Runnable activate){
        this(source,document,remoteAllowed,muted,open,activate,null);
    }
    MarkdownVideoPanel(String source,File document,java.util.function.BooleanSupplier remoteAllowed,boolean muted,java.util.function.Consumer<String> open,Runnable activate,VideoBackend backend){
        super(new BorderLayout(0,4));
        player=backend==null?new VideoPlayer(source,document,remoteAllowed,muted,value->{snapshot=value;queue();},image->{frame=image;queue();})
            :new VideoPlayer(source,document,remoteAllowed,muted,value->{snapshot=value;queue();},image->{frame=image;queue();},backend,()->{throw new IllegalStateException("audio unavailable");});snapshot=player.snapshot();
        canvas=new JPanel(){@Override protected void paintComponent(Graphics graphics){super.paintComponent(graphics);var image=frame;if(image==null){graphics.setColor(new Color(0x999999));String label="Video";graphics.drawString(label,Math.max(8,(getWidth()-graphics.getFontMetrics().stringWidth(label))/2),Math.max(20,getHeight()/2));return;}double scale=Math.min(getWidth()/(double)image.getWidth(),getHeight()/(double)image.getHeight());int w=(int)Math.round(image.getWidth()*scale),h=(int)Math.round(image.getHeight()*scale);var g=(Graphics2D)graphics.create();try{g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);g.drawImage(image,(getWidth()-w)/2,(getHeight()-h)/2,w,h,null);}finally{g.dispose();}}};
        canvas.setBackground(new Color(0x101216));canvas.getAccessibleContext().setAccessibleName("Video preview");add(canvas,BorderLayout.CENTER);
        var controls=new JPanel(new WrappingFlowLayout(new FlowLayout(FlowLayout.LEADING,6,2)));controls.add(play);controls.add(cancel);controls.add(mute);controls.add(time);controls.add(external);
        var bottom=new JPanel(new BorderLayout(0,2));bottom.add(seek,BorderLayout.NORTH);bottom.add(controls,BorderLayout.CENTER);var loading=new JPanel(new BorderLayout(6,0));loading.add(status,BorderLayout.CENTER);loading.add(progress,BorderLayout.SOUTH);bottom.add(loading,BorderLayout.SOUTH);add(bottom,BorderLayout.SOUTH);
        play.setName("markdown.video.play");cancel.setName("markdown.video.cancel");seek.setName("markdown.video.seek");progress.setName("markdown.video.progress");
        play.addActionListener(event->{activate.run();if(player.snapshot().state()==VideoPlayer.State.PLAYING)player.pause();else player.play();apply();});
        cancel.addActionListener(event->{player.cancel();apply();});mute.addActionListener(event->player.muted(!player.snapshot().muted()));external.addActionListener(event->open.accept(source));
        seek.addChangeListener(event->{if(updating)return;var current=player.snapshot();time.setText(clock(current.duration()*seek.getValue()/1000d)+" / "+clock(current.duration()));if(!seek.getValueIsAdjusting()&&current.duration()>0)player.seek(current.duration()*seek.getValue()/1000d);});
        getInputMap(WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(KeyStroke.getKeyStroke("ESCAPE"),"cancelVideo");getActionMap().put("cancelVideo",new AbstractAction(){public void actionPerformed(java.awt.event.ActionEvent event){player.cancel();}});
        addHierarchyListener(event->visibilityChanged());
        apply();
    }
    private void queue(){if(!queued.compareAndSet(false,true))return;SwingUtilities.invokeLater(()->{queued.set(false);if(!closed)apply();});}
    private void apply(){
        var value=snapshot;if(value==null)return;boolean loading=value.state()==VideoPlayer.State.LOADING;play.setText(loading?"Loading…":value.state()==VideoPlayer.State.PLAYING?"Pause":value.state()==VideoPlayer.State.ENDED?"Replay":value.state()==VideoPlayer.State.IDLE?"Load video":"Play");play.setEnabled(!loading);cancel.setVisible(loading);mute.setText(value.muted()?"Unmute":"Mute");mute.setEnabled(value.audio());mute.setToolTipText(value.audio()?"Toggle video audio":"This video has no audio track");
        String message=value.message();if(loading&&value.bytes()>0)message+=" — "+String.format(Locale.ROOT,"%.1f MB",value.bytes()/1048576d)+(value.total()>0?String.format(Locale.ROOT," / %.1f MB (%d%%)",value.total()/1048576d,Math.min(100,value.bytes()*100/value.total())):"");status.setText(message);status.setToolTipText(message);
        progress.setVisible(loading);progress.setIndeterminate(loading&&value.total()<=0&&isShowing()&&UiMotion.enabled(this));progress.setValue(value.total()>0?(int)Math.min(100,value.bytes()*100/value.total()):0);
        if(!seek.getValueIsAdjusting())time.setText(clock(value.position())+" / "+clock(value.duration()));updating=true;try{seek.setEnabled(value.duration()>0&&!loading);if(!seek.getValueIsAdjusting())seek.setValue(value.duration()>0?(int)(value.position()*1000/value.duration()):0);}finally{updating=false;}
        if(shownFrame!=frame){shownFrame=frame;canvas.repaint();}
        if(shownState!=value.state()){shownState=value.state();revalidate();}
    }
    static String clock(double seconds){int whole=(int)Math.max(0,seconds);return String.format(Locale.ROOT,"%d:%02d",whole/60,whole%60);}
    void visibilityChanged(){
        if(getClientProperty("shed.videoRebinding") instanceof java.util.function.BooleanSupplier rebinding&&rebinding.getAsBoolean())return;
        boolean showing=isShowing()&&!getVisibleRect().isEmpty();
        if(wasShowing&&!showing){if(player.snapshot().state()==VideoPlayer.State.LOADING)player.cancel();else player.pause();progress.setIndeterminate(false);}wasShowing=showing;
    }
    void pause(){if(player.snapshot().state()==VideoPlayer.State.LOADING)player.cancel();else player.pause();}
    VideoPlayer player(){return player;}
    @Override public void close(){if(closed)return;closed=true;progress.setIndeterminate(false);player.close();frame=null;}
}
