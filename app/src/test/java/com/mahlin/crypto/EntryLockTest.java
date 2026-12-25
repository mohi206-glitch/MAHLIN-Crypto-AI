package com.mahlin.crypto;

import android.content.Intent;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.util.concurrent.TimeUnit;
import java.security.SecureRandom;
import javax.crypto.spec.SecretKeySpec;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=34)
public class EntryLockTest {
    private static final SecureRandom rng = new SecureRandom();
    private static final byte[] key = new byte[32];
    static { rng.nextBytes(key); }

    public static class TestHost extends MainActivity {
        @Override PinStore.Keys pinKeys() { return create -> new SecretKeySpec(key,"HmacSHA256"); }
        @Override void refreshToobit() {}
        @Override void paintStream() {}
    }

    static Button find(View v, String label) {
        if (v instanceof Button && ((Button)v).getText().toString().equals(label)) return (Button)v;
        if (v instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)v;
            for (int i=0;i<group.getChildCount();i++) {
                Button b=find(group.getChildAt(i),label);
                if (b!=null) return b;
            }
        }
        return null;
    }
    static void click(MainActivity a,String label) {
        Button b=find(a.getWindow().getDecorView(),label);
        assertNotNull(b);
        b.performClick();
    }
    static void enter(MainActivity a,String pin) throws Exception {
        for (char c:pin.toCharArray()) click(a,String.valueOf(c));
        EntryLock.worker.submit(()->{}).get(15,TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    static String randomPin() { return String.valueOf(1000+rng.nextInt(9000)); }
    static String setupPin(MainActivity a) throws Exception {
        String pin=randomPin();
        enter(a,pin);
        assertNull(a.root);
        enter(a,pin);
        assertNotNull(a.root);
        return pin;
    }

    @Test public void actualEntryFromNotificationAndBack() {
        Intent open=new Intent(RuntimeEnvironment.getApplication(),MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try(var controller=Robolectric.buildActivity(MainActivity.class,open).setup()) {
            MainActivity a=controller.get();
            assertNull(a.root);
            assertTrue(a.lock.visible());
            assertTrue((a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE)!=0);
            a.onBackPressed();
            assertTrue(a.isFinishing());
        }
    }

    @Test public void confirmationChangeRestartAndPause() throws Exception {
        try(var c=Robolectric.buildActivity(TestHost.class).setup()) {
            TestHost a=c.get();
            WatchSettings.prefs(a).edit().putInt("lev27",3).commit();
            String old=randomPin(), next="0"+old.substring(1);
            enter(a,old); enter(a,next);
            assertFalse(a.lock.store.configured());
            assertNull(a.root);
            enter(a,old); enter(a,old);
            assertNotNull(a.root);
            assertEquals(3,a.lev);
            a.go("alerts");
            click(a,"تغییر رمز ورود");
            enter(a,next);
            assertTrue(a.lock.visible());
            enter(a,old); enter(a,next); enter(a,next);
            assertFalse(a.lock.visible());
            c.pause().stop().restart().start().resume();
            assertTrue(a.lock.visible());
            assertNull(a.root.getParent());
            enter(a,old);
            assertTrue(a.lock.visible());
            enter(a,next);
            assertFalse(a.lock.visible());
            c.recreate();
            assertNull(c.get().root);
            assertTrue(c.get().lock.visible());
            enter(c.get(),next);
            assertNotNull(c.get().root);
            assertEquals(3,c.get().lev);
        }
    }

    @Test public void pauseWhileCheckingCannotOpenAnOldSession() throws Exception {
        try(var c=Robolectric.buildActivity(TestHost.class).setup()) {
            String pin=setupPin(c.get());
            c.recreate();
            TestHost a=c.get();
            for(char digit:pin.toCharArray()) click(a,String.valueOf(digit));
            c.pause();
            EntryLock.worker.submit(()->{}).get(15,TimeUnit.SECONDS);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            c.resume();
            assertTrue(a.lock.visible());
            assertNull(a.root);
            enter(a,pin);
            assertNotNull(a.root);
        }
    }

    @Test public void missingDeviceKeyDoesNotResetPin() throws Exception {
        try(var c=Robolectric.buildActivity(TestHost.class).setup()) {
            String pin=setupPin(c.get());
            PinStore unavailable=new PinStore(c.get(),create->{throw new java.security.KeyStoreException();});
            byte[] digits=new byte[4];
            for(int i=0;i<4;i++) digits[i]=(byte)(pin.charAt(i)-'0');
            assertThrows(java.security.KeyStoreException.class,()->unavailable.verify(digits));
            assertTrue(unavailable.configured());
            assertThrows(IllegalStateException.class,()->unavailable.set(digits,false));
            c.recreate();
            enter(c.get(),pin);
            assertNotNull(c.get().root);
        }
    }

    @Test public void throttlingSurvivesRecreation() throws Exception {
        try(var c=Robolectric.buildActivity(TestHost.class).setup()) {
            String pin=setupPin(c.get());
            c.recreate();
            for(int i=0;i<5;i++) enter(c.get(),"0"+pin.substring(1));
            assertTrue(c.get().lock.store.remaining()>0);
            c.recreate();
            enter(c.get(),pin);
            assertNull(c.get().root);
            assertEquals(3600000L,PinStore.delay(30));
        }
    }
}
