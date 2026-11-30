package shed;

import static org.junit.jupiter.api.Assertions.*;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ApplicationIconTest {
    @Test void cachedToolkitDecodePreservesTheBundledImagePixels()throws Exception{
        var icon=ApplicationIcon.image();assertNotNull(icon);assertSame(icon,ApplicationIcon.image());
        try(var source=getClass().getResourceAsStream("/assets/logo/shed.png")){
            var expected=ImageIO.read(source);assertEquals(expected.getWidth(),icon.getWidth(null));assertEquals(expected.getHeight(),icon.getHeight(null));
            for(var background:new java.awt.Color[]{java.awt.Color.WHITE,new java.awt.Color(0x202020)}){
                var actual=paint(icon,background);var reference=paint(expected,background);
                assertArrayEquals(reference.getRGB(0,0,reference.getWidth(),reference.getHeight(),null,0,reference.getWidth()),actual.getRGB(0,0,actual.getWidth(),actual.getHeight(),null,0,actual.getWidth()));
            }
        }
    }
    private static BufferedImage paint(java.awt.Image source,java.awt.Color background){
        var result=new BufferedImage(source.getWidth(null),source.getHeight(null),BufferedImage.TYPE_INT_RGB);var g=result.createGraphics();
        try{g.setColor(background);g.fillRect(0,0,result.getWidth(),result.getHeight());g.drawImage(source,0,0,null);}finally{g.dispose();}return result;
    }
}
