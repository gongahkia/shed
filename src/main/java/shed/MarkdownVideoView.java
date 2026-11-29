package shed;

import java.awt.*;
import javax.swing.text.ComponentView;
import javax.swing.text.Element;

/** Reserves a stable player area before either runtime or video bytes are loaded. */
final class MarkdownVideoView extends ComponentView {
    private final MarkdownVideoRegistry registry;
    MarkdownVideoView(Element element,MarkdownVideoRegistry registry){super(element);this.registry=registry;}
    @Override protected Component createComponent(){return registry.panel(getElement());}
    @Override public float getPreferredSpan(int axis){int width=getContainer()==null?640:Math.max(1,getContainer().getWidth()-56);return axis==X_AXIS?width:Math.max(220,Math.min(500,width*9/16))+110;}
    @Override public float getMinimumSpan(int axis){return axis==X_AXIS?32:getPreferredSpan(axis);}
    @Override public float getMaximumSpan(int axis){return axis==X_AXIS?Integer.MAX_VALUE:getPreferredSpan(axis);}
    @Override public void paint(Graphics graphics,Shape allocation){
        super.paint(graphics,allocation);
        if(getContainer()!=null&&!getContainer().isShowing()&&getComponent() instanceof Container component){layout(component);var bounds=allocation.getBounds();var local=graphics.create(bounds.x,bounds.y,bounds.width,bounds.height);try{component.paint(local);}finally{local.dispose();}}
    }
    private static void layout(Container container){container.doLayout();for(var child:container.getComponents())if(child instanceof Container nested)layout(nested);}
}
