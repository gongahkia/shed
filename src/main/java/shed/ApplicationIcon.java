package shed;

import java.awt.Image;
import javax.swing.ImageIcon;

/** The bundled image decoded once, without ImageIO plugin discovery on window creation. */
final class ApplicationIcon {
    private ApplicationIcon() { }
    static Image image() { return Holder.IMAGE; }
    private static final class Holder {
        static final Image IMAGE = load();
        private static Image load() {
            var resource=ApplicationIcon.class.getResource("/assets/logo/shed.png");
            if(resource==null)return null;
            var icon=new ImageIcon(resource);
            return icon.getIconWidth()>0&&icon.getIconHeight()>0?icon.getImage():null;
        }
    }
}
