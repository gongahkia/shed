package shed;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

/** Pipeline choice only; no AWT is started. */
class MacRenderingPipelineTest {
    @Test void macOsDefaultsToOpenGl(){assertEquals("false",MacRenderingPipeline.choose("Mac OS X",null,null));assertEquals("false",MacRenderingPipeline.choose("Mac OS X",null,"opengl"));}
    @Test void environmentOptsBackIntoMetal(){assertNull(MacRenderingPipeline.choose("Mac OS X",null,"metal"));assertNull(MacRenderingPipeline.choose("Mac OS X",null," Metal "));}
    @Test void explicitPropertyAlwaysWins(){assertNull(MacRenderingPipeline.choose("Mac OS X","true",null));assertNull(MacRenderingPipeline.choose("Mac OS X","false","metal"));}
    @Test void otherPlatformsAreUntouched(){assertNull(MacRenderingPipeline.choose("Linux",null,null));assertNull(MacRenderingPipeline.choose("Windows 11",null,null));}
}
