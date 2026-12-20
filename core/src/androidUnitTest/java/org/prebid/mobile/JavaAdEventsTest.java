package org.prebid.mobile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.prebid.mobile.events.AdEventListener;
import org.prebid.mobile.events.AdEventStage;
import org.prebid.mobile.events.AdEventType;
import org.prebid.mobile.events.AdEvents;

/** The ad event stream from Java: static calls and a lambda listener. */
public class JavaAdEventsTest {
    @Before
    public void setUp() {
        FakesKt.setUpSdk();
        AdEvents.removeAllListeners();
    }

    @After
    public void tearDown() {
        AdEvents.removeAllListeners();
        TargetingParams.setSubjectToCOPPA(null);
    }

    @Test
    public void listenersAreLambdasAndCallsAreStatic() {
        AdEventListener listener = event -> {
            Map<String, Object> params = event.toMap();
            assertEquals(event.getName(), params.get("event"));
        };
        AdEvents.addListener(listener);
        AdEvents.removeListener(listener);

        assertEquals("viewable_impression", AdEventType.VIEWABLE_IMPRESSION.getEventName());
        assertEquals(AdEventStage.VIEWABILITY, AdEventType.VIEWABLE_IMPRESSION.getStage());

        assertTrue(AdEvents.isAllowedByConsent());
        TargetingParams.setSubjectToCOPPA(true);
        assertFalse(AdEvents.isAllowedByConsent());
    }
}
