package shed;

import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.nio.file.*;
import java.util.*;
import javax.swing.*;

/** A small task form over the existing attachment, watcher and workbench lifecycle. */
final class AgentTaskLauncher {
    /** The chat providers, plus a custom CLI that reads the task on standard input. */
    private record Choice(CliChatProtocol.Provider provider){
        String title(){return provider==null?"Other CLI":provider.title;}
        String name(){return provider==null?"Agent":provider.title;}
        String command(){return MiniJson.stringify(provider==null?List.of("/path/to/agent-cli"):provider.taskCommand(provider.executable));}
        @Override public String toString(){return title();}
    }
    private AgentTaskLauncher(){}
    static void show(Texteditor editor) {
        var root=editor.workspaceController.activeRoot();var delegation=editor.agentDelegation();
        if(root==null){editor.showMessage("Open a project before delegating a task.");return;}
        if(delegation.lease.running()){editor.showMessage("A delegation request is already running. Take back control first.");return;}
        var choices=new ArrayList<Choice>();for(var provider:CliChatProtocol.Provider.values())choices.add(new Choice(provider));choices.add(new Choice(null));
        var provider=new JComboBox<>(choices.toArray(Choice[]::new));provider.setName("agent.launchProvider");
        provider.setRenderer((list,value,index,selected,focus)->{var label=(JLabel)new DefaultListCellRenderer().getListCellRendererComponent(list,value,index,selected,focus);label.putClientProperty("html.disable",true);label.setIcon(ProviderIcons.forValue(value==null?"":value.title(),label.getBackground()));return label;});
        var command=FlatWorkbenchControls.textField("[\"/path/to/cli\", \"argument\"]");command.setName("agent.launchCommand");
        var name=FlatWorkbenchControls.textField("Shown while the agent works");name.setName("agent.launchName");
        Runnable sync=()->{var choice=(Choice)provider.getSelectedItem();command.setText(choice.command());name.setText(choice.name());};
        provider.addActionListener(e->sync.run());sync.run();
        var task=new JTextArea(6,48);task.setLineWrap(true);task.setWrapStyleWord(true);task.setName("agent.task");
        var font=UIManager.getFont("Label.font");if(font!=null)task.setFont(font);
        var taskScroll=new JScrollPane(task);taskScroll.setBorder(new WorkbenchStyle.FieldBorder());
        task.addFocusListener(new java.awt.event.FocusAdapter(){
            @Override public void focusGained(java.awt.event.FocusEvent e){taskScroll.repaint();}
            @Override public void focusLost(java.awt.event.FocusEvent e){taskScroll.repaint();}
        });
        var form=new JPanel(new GridBagLayout());int gap=WorkbenchStyle.px(6);
        row(form,0,"CLI",provider,gap);row(form,1,"Display name",name,gap);row(form,2,"Command",command,gap);
        var taskLabel=new JLabel("Task");taskLabel.setLabelFor(task);
        var c=new GridBagConstraints();c.gridx=0;c.gridy=3;c.gridwidth=2;c.anchor=GridBagConstraints.WEST;c.insets=new Insets(gap*2,0,gap,0);form.add(taskLabel,c);
        c=new GridBagConstraints();c.gridx=0;c.gridy=4;c.gridwidth=2;c.weightx=1;c.weighty=1;c.fill=GridBagConstraints.BOTH;form.add(taskScroll,c);
        var folder=root.getFileName()==null?root.toString():root.getFileName().toString();
        var prompt=new AgentPrompt(editor,"agent.launch","Delegate Task","Delegate a task","Start Task",true)
            .detail(folder+" · the command runs directly, never through a shell; the task is sent on standard input")
            .body(form)
            .note("Uses the CLI's existing login and tool permissions; Shed adds no permission-bypass flags. You approve window control before the CLI starts.")
            .focus(task);
        prompt.onPrimary(()->{
            try {
                var argv=ManagedAgentTask.command(command.getText());String description=task.getText(),agent=name.getText().trim();
                if(description.isBlank())return "Describe the task first.";
                String request=AgentTaskInstructions.prompt(description,agent),id=UUID.randomUUID().toString();
                // Validate before starting a listener or changing the current permission lease.
                var validation=new AgentDelegation();validation.request(id,agent,description);
                delegation.requireApproval();
                String unavailable=editor.ensureAgentControl();if(unavailable!=null)return unavailable;
                var job=new java.util.concurrent.atomic.AtomicInteger(-1);
                delegation.launchDescription("Command: "+MiniJson.stringify(argv)+".");
                delegation.whenActive(()->{
                    var server=editor.visualAttachment();if(server==null)throw new IllegalStateException("Attachment unavailable");
                    Path descriptor=server.descriptor();
                    job.set(editor.asyncJobService.submit("Agent task · "+agent,token->{
                        return ManagedAgentTask.run(argv,root,descriptor,id,request,null,()->!token.isCancelled()&&delegation.lease.allowed(id),8*60_000);
                    },(snapshot,result,error)->{
                        if(!delegation.lease.allowed(id))return;
                        if(error!=null||result==null){delegation.lease.revoke("failed");delegation.takeBack();editor.showMessage("Agent task failed; control returned to you. Check Tasks for details.");}
                        else delegation.finishTask(id,"CLI exit: "+result.exit()+"\n\nAgent-reported output:\n"+result.output(),result.exit()==0);
                    }));
                },()->{if(job.get()>=0)editor.asyncJobService.cancel(job.get());});
                delegation.command("request",id,agent,description);return null;
            } catch(Exception invalid) {return Objects.toString(invalid.getMessage(),"Could not start the selected CLI");}
        });
        prompt.open(editor,560,500);
    }
    private static void row(JPanel form,int y,String text,JComponent field,int gap){
        var label=new JLabel(text);label.setLabelFor(field);
        var c=new GridBagConstraints();c.gridx=0;c.gridy=y;c.anchor=GridBagConstraints.WEST;c.insets=new Insets(y==0?0:gap,0,0,gap*2);form.add(label,c);
        c=new GridBagConstraints();c.gridx=1;c.gridy=y;c.weightx=1;c.fill=GridBagConstraints.HORIZONTAL;c.insets=new Insets(y==0?0:gap,0,0,0);form.add(field,c);
    }
}
