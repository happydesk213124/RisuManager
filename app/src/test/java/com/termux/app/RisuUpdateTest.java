package com.termux.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class RisuUpdateTest {
    @Test public void migrateOnlySharedReleaseRepo(){
        String shared="happydesk213124/RisuManager";
        assertEquals(shared+"-Full",ManagerUpgrade.channel(shared,"Full"));
        assertEquals(shared+"-Lite",ManagerUpgrade.channel(shared.toLowerCase(java.util.Locale.ROOT),"Lite"));
        assertEquals("example/my-builds",ManagerUpgrade.channel("example/my-builds","Lite"));
        assertEquals(shared+"-Full",ManagerUpgrade.channel(shared+"-Full","Full"));
    }
    @Test public void releaseChannelsAreDistinct(){
        assertEquals("RisuManager-Full-0.128.0.apk",ManagerUpgrade.asset("Full","0.128.0"));
        assertEquals("RisuManager-Lite-0.128.0.apk",ManagerUpgrade.asset("Lite","0.128.0"));
        assertTrue(ManagerUpgrade.validRepo("example/risu-manager"));
        assertFalse(ManagerUpgrade.validRepo("example/../other"));
        assertFalse(ManagerUpgrade.validRepo("https://example.com/repo"));
    }
    @Test public void releaseNotesKeepLineBreaks(){
        assertEquals("변경 내역\n• 설정 개선",RisuUpdate.releaseText("## 변경 내역\n- **설정** 개선"));
    }
    @Test public void versionsCompareAsNumbers(){
        assertTrue(RisuUpdate.compare("v1.10.0","1.9.9")>0);
        assertTrue(RisuUpdate.compare("0.11.0","v1.1.0")<0);
        assertEquals(0,RisuUpdate.compare("v1.2","1.2.0"));
        assertEquals(0,RisuUpdate.compare("1.19.0","v1.19.0"));
    }

    @Test public void onlyNumericReleaseTags(){
        assertTrue(RisuUpdate.numeric("v1.19.0"));
        assertTrue(RisuUpdate.numeric("1.1.2"));
        assertFalse(RisuUpdate.numeric("v1.20.0-beta"));
        assertFalse(RisuUpdate.numeric("main"));
        assertFalse(RisuUpdate.numeric("v1.2/feature"));
    }
}
