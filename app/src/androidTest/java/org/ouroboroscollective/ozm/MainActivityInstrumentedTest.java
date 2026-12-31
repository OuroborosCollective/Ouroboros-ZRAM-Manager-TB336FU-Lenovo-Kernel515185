package org.ouroboroscollective.ozm;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertNotNull;

/** A01/A06 smoke coverage on a real Android runtime, not a hardware acceptance claim. */
@RunWith(AndroidJUnit4.class)
public class MainActivityInstrumentedTest {
    @Test public void activityRecreateKeepsUsableLayout() {
        try (ActivityScenario<MainActivity> scenario = ActivityScenario.launch(MainActivity.class)) {
            scenario.recreate();
            scenario.onActivity(activity -> assertNotNull(activity.findViewById(R.id.root)));
        }
    }
}
