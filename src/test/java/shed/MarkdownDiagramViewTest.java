package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.image.BufferedImage;
import javax.swing.*;
import org.junit.jupiter.api.Test;

class MarkdownDiagramViewTest {
    @Test void zoomButtonsExpandCanvasEnablePanAndFitRestoresBounds() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            var image=new BufferedImage(1600,400,BufferedImage.TYPE_INT_ARGB);
            var panel=new MarkdownDiagramView.DiagramPanel(image,new JLabel());panel.setSize(500,240);layout(panel);
            var scroll=find(panel,JScrollPane.class);var canvas=scroll.getViewport().getView();
            int initial=canvas.getPreferredSize().width;
            assertTrue(initial<=500);
            button(panel,"100%").doClick(0);layout(panel);
            assertEquals(1600,canvas.getPreferredSize().width);assertTrue(scroll.getHorizontalScrollBar().isVisible());
            button(panel,"+").doClick(0);layout(panel);assertEquals(2000,canvas.getPreferredSize().width);
            button(panel,"−").doClick(0);assertEquals(1600,canvas.getPreferredSize().width);
            button(panel,"Fit").doClick(0);layout(panel);assertTrue(canvas.getPreferredSize().width<=500);
            for(int i=0;i<30;i++)button(panel,"+").doClick(0);assertEquals(12800,canvas.getPreferredSize().width);
            for(int i=0;i<60;i++)button(panel,"−").doClick(0);assertEquals(160,canvas.getPreferredSize().width);
        });
    }
    @Test void generatedMermaidUsesInteractiveViewInTheActualHtmlPreview() throws Exception {
        try(var assets=new MarkdownPreviewAssets()) {
            String html=MarkdownPreviewRenderer.render("```mermaid\nflowchart LR\nA-->B\n```","Diagram",new java.awt.Font(java.awt.Font.DIALOG,0,13),java.awt.Color.WHITE,java.awt.Color.BLACK,assets,null);
            assertTrue(html.contains("alt=\"Mermaid diagram\""));
            SwingUtilities.invokeAndWait(()->{
                var pane=new JEditorPane();pane.setEditorKit(new MarkdownPreviewHtmlKit());pane.setText(html);pane.setSize(600,500);
                pane.getPreferredSize();layout(pane);
                var image=new BufferedImage(600,500,BufferedImage.TYPE_INT_RGB);var graphics=image.createGraphics();
                try{pane.paint(graphics);}finally{graphics.dispose();}
                assertNotNull(button(pane,"Fit"),"generated diagram must expose its zoom controls");
                button(pane,"100%").doClick(0);button(pane,"+").doClick(0);
            });
        }
    }
    private static JButton button(java.awt.Container owner,String text){for(var child:owner.getComponents()){if(child instanceof JButton button&&button.getText().equals(text))return button;if(child instanceof java.awt.Container nested){var result=button(nested,text);if(result!=null)return result;}}return null;}
    private static <T> T find(java.awt.Container owner,Class<T> type){for(var child:owner.getComponents()){if(type.isInstance(child))return type.cast(child);if(child instanceof java.awt.Container nested){var result=find(nested,type);if(result!=null)return result;}}return null;}
    private static void layout(java.awt.Container owner){owner.doLayout();for(var child:owner.getComponents())if(child instanceof java.awt.Container nested)layout(nested);}
}
