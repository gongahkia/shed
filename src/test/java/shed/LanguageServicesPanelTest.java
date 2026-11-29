package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.*;
import java.nio.file.Path;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LanguageServicesPanelTest {
    @TempDir Path directory;
    private static final class Host implements ManagedLanguageServicesPanel.Host {
        String extension="java",saved;int restarts;
        public AsyncJobService jobs(){throw new AssertionError("Opening or refreshing the panel must not start installation or detection");}
        public String activeExtension(){return extension;}
        public String summary(){return extension+" — server unavailable";}
        public String command(ManagedLanguageCatalog.Entry entry){return entry.command();}
        public String arguments(ManagedLanguageCatalog.Entry entry){return "--stdio";}
        public void configure(ManagedLanguageCatalog.Entry entry,String command,String arguments){saved=entry.languageId()+":"+command+":"+arguments;}
        public void restart(ManagedLanguageCatalog.Entry entry){restarts++;}
    }
    private ManagedLanguageServicesPanel panel(Host host){
        var detector=new LanguageServerDetector(command->{throw new AssertionError("No implicit probe");},null,null);
        var service=new ManagedLanguageSupportService(detector,ManagedLanguageDistributionCatalog.trust(),directory,ManagedLanguageSupportTrust.Platform.LINUX);
        return new ManagedLanguageServicesPanel(host,service,null);
    }
    private static Component find(Container root,String name){
        for(Component child:root.getComponents()){
            if(name.equals(child.getName()))return child;
            if(child instanceof Container container){var result=find(container,name);if(result!=null)return result;}
        }return null;
    }
    @Test void activeFileSelectsItsServiceAndStatusWithoutRunningTools()throws Exception{
        SwingUtilities.invokeAndWait(()->{
            var host=new Host();var panel=panel(host);
            try{
                var catalog=(JList<?>)find(panel,"language.catalog");
                assertEquals(ManagedLanguageCatalog.java(),catalog.getSelectedValue());
                host.extension="py";panel.refresh();assertEquals(ManagedLanguageCatalog.python(),catalog.getSelectedValue());
                assertTrue(((JLabel)find(panel,"language.status")).getText().startsWith("py"));
                var command=(JTextField)find(panel,"language.command");command.setText("unfinished draft");panel.refresh();assertEquals("unfinished draft",command.getText());
                ((JButton)find(panel,"language.restart")).doClick();assertEquals(1,host.restarts);
            }finally{panel.close();}
        });
    }
    @Test void configurationIsAccessibleWithoutCommandsAndRejectsMalformedArguments()throws Exception{
        SwingUtilities.invokeAndWait(()->{
            var host=new Host();var panel=panel(host);
            try{
                var command=(JTextField)find(panel,"language.command");var arguments=(JTextField)find(panel,"language.arguments");
                assertEquals(Boolean.TRUE,command.getClientProperty("shed.agent.disabled"));
                assertEquals(Boolean.TRUE,((JButton)find(panel,"language.configure")).getClientProperty("shed.agent.disabled"));
                command.setText("/tools/server");arguments.setText("'unfinished");
                ((JButton)find(panel,"language.configure")).doClick();assertNull(host.saved);
                arguments.setText("--stdio");((JButton)find(panel,"language.configure")).doClick();
                assertTrue(host.saved.contains("/tools/server:--stdio"));
            }finally{panel.close();}
        });
    }
}
