package com.mahlin.crypto;

import android.view.Gravity;
import android.widget.*;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import java.util.Arrays;
import java.util.concurrent.*;
import static androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG;

final class EntryLock {
    enum Step { CURRENT, NEW, CONFIRM, LOGIN }
    static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final MainActivity host;
    final PinStore store;
    private final byte[] digits = new byte[4];
    private byte[] first;
    private int count, generation;
    private boolean busy, resumed, changing;
    private Step step;
    private TextView title, dots, message;
    private BiometricPrompt prompt;

    EntryLock(MainActivity host, PinStore store) {
        this.host = host;
        this.store = store;
    }

    boolean visible() { return step != null; }
    void resume() {
        // A setup write can finish after the activity was paused.
        if (!changing && step == Step.NEW && store.configured()) show(false);
        resumed = true;
    }
    void clear() {
        generation++;
        if (prompt != null) prompt.cancelAuthentication();
        prompt = null;
        busy = false;
        step = null;
        if (first != null) Arrays.fill(first,(byte)0);
        first = null;
        wipe();
    }
    private void wipe() {
        Arrays.fill(digits,(byte)0);
        count = 0;
        if (dots != null) dots.setText("○ ○ ○ ○");
    }

    void show(boolean change) {
        clear();
        resumed = change;
        changing = change;
        step = change ? Step.CURRENT : store.configured() ? Step.LOGIN : Step.NEW;
        ScrollView scroll = new ScrollView(host);
        scroll.setBackgroundColor(host.BG);
        scroll.setFillViewport(true);
        LinearLayout box = host.vertical();
        box.setGravity(Gravity.CENTER);
        int p = host.dp(18);
        box.setPadding(p,p,p,p);
        scroll.addView(box);
        box.addView(host.text("MAHLIN",26,host.GOLD));
        title = host.text("",18,host.INK);
        box.addView(title);
        dots = host.text("○ ○ ○ ○",26,host.GOLD);
        box.addView(dots);
        message = host.text("",14,host.RED);
        box.addView(message);
        for (String line : new String[]{"123","456","789"," 0⌫"}) {
            LinearLayout row = host.horizontal();
            row.setLayoutDirection(android.view.View.LAYOUT_DIRECTION_LTR);
            for (char digit : line.toCharArray()) {
                Button button = host.btn(String.valueOf(digit),()->press(digit));
                button.setTextSize(20);
                button.setFilterTouchesWhenObscured(true);
                if (digit==' ') button.setVisibility(android.view.View.INVISIBLE);
                if (digit=='⌫') button.setContentDescription("پاک کردن");
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,host.dp(54),1);
                lp.setMargins(5,5,5,5);
                row.addView(button,lp);
            }
            host.put(box,row);
        }
        if (step==Step.LOGIN && store.biometric() && canUseBiometrics())
            host.put(box,host.btn("ورود با اثر انگشت یا بیومتریک قوی",()->authenticate(false)));
        updateTitle();
        host.setContentView(scroll);
    }

    private void updateTitle() {
        switch(step) {
            case LOGIN: title.setText("رمز چهاررقمی را وارد کنید"); break;
            case CURRENT: title.setText("رمز فعلی را وارد کنید"); break;
            case NEW: title.setText("رمز چهاررقمی جدید انتخاب کنید"); break;
            case CONFIRM: title.setText("رمز جدید را تکرار کنید"); break;
        }
    }

    private void press(char digit) {
        if (!resumed || busy || !visible() || prompt!=null) return;
        message.setText("");
        if (digit=='⌫') {
            if (count>0) digits[--count]=0;
        } else digits[count++]=(byte)(digit-'0');
        StringBuilder mask = new StringBuilder();
        for (int i=0; i<4; i++) {
            if (i>0) mask.append(' ');
            mask.append(i<count ? '●' : '○');
        }
        dots.setText(mask);
        if (count<4) return;
        if (step==Step.NEW) {
            first = digits.clone();
            wipe();
            step = Step.CONFIRM;
            updateTitle();
            return;
        }
        if (step==Step.CONFIRM && !Arrays.equals(first,digits)) {
            Arrays.fill(first,(byte)0);
            wipe();
            step = Step.NEW;
            updateTitle();
            message.setText("رمزها یکسان نبودند");
            return;
        }
        final byte[] pin = digits.clone();
        wipe();
        final Step action = step;
        final boolean replace = changing;
        run(()->{
            try {
                if (action==Step.CONFIRM) { store.set(pin,replace); return true; }
                return store.verify(pin);
            } finally { Arrays.fill(pin,(byte)0); }
        }, ok->{
            if (!ok) {
                long seconds = (store.remaining()+999)/1000;
                message.setText(seconds>0 ? "تلاش دوباره پس از "+seconds+" ثانیه" : "رمز اشتباه است");
            } else if (action==Step.CURRENT) {
                step = Step.NEW;
                updateTitle();
            } else host.openMarket();
        });
    }

    private void run(Callable<Boolean> task, java.util.function.Consumer<Boolean> done) {
        busy = true;
        int id = generation;
        worker.execute(()->{
            Boolean result;
            try { result = task.call(); } catch (Exception e) { result = null; }
            Boolean value = result;
            host.handler.post(()->{
                if (id!=generation || !resumed || host.isFinishing()) {
                    if (resumed && !changing && step==Step.NEW && store.configured()) {
                        show(false);
                        resume();
                    }
                    return;
                }
                busy = false;
                if (value==null) {
                    if (visible()) show(false);
                    resumed=true;
                    host.demoToast("خطا در دسترسی به قفل امن دستگاه");
                } else done.accept(value);
            });
        });
    }

    boolean canUseBiometrics() {
        return BiometricManager.from(host).canAuthenticate(BIOMETRIC_STRONG)==BiometricManager.BIOMETRIC_SUCCESS;
    }
    void toggleBiometric() {
        if (!resumed || visible() || busy || prompt!=null) return;
        if (store.biometric()) enable(false);
        else authenticate(true);
    }
    private void enable(boolean enabled) {
        run(()->{store.biometric(enabled);return true;},ok->host.render());
    }
    private void authenticate(boolean enrolling) {
        if (!resumed || busy || prompt!=null || !canUseBiometrics()) return;
        int id = generation;
        prompt = new BiometricPrompt(host, host.handler::post, new BiometricPrompt.AuthenticationCallback(){
            @Override public void onAuthenticationError(int code, CharSequence error) {
                if (generation!=id) return;
                prompt=null;
                if (visible()) message.setText("با رمز وارد شوید");
            }
            @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                if (generation!=id || !resumed || prompt==null || host.isFinishing()) return;
                prompt=null;
                if (enrolling && !visible()) enable(true);
                else if (step==Step.LOGIN && store.biometric()) host.openMarket();
            }
        });
        prompt.authenticate(new BiometricPrompt.PromptInfo.Builder()
                .setTitle(enrolling?"فعال‌سازی ورود بیومتریک":"ورود به MAHLIN")
                .setAllowedAuthenticators(BIOMETRIC_STRONG).setNegativeButtonText("انصراف").build());
    }
}
