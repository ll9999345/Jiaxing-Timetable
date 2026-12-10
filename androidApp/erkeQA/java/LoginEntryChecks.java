package cn.local.jxda.assistant;

import android.app.Instrumentation;
import android.content.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Real Activity/lifecycle checks; this package has no Internet permission. */
final class LoginEntryChecks {
    static int checks;
    static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    static boolean onUi(Instrumentation runner,BooleanSupplier value){
        AtomicBoolean out=new AtomicBoolean();runner.runOnMainSync(()->out.set(value.getAsBoolean()));return out.get();
    }
    static void await(Instrumentation runner,BooleanSupplier value)throws Exception {
        long until=System.currentTimeMillis()+4000;
        while(System.currentTimeMillis()<until){if(onUi(runner,value))return;Thread.sleep(20);}
        throw new AssertionError("login entry did not reach expected state");
    }
    static LoginActivity open(Instrumentation runner,Context c){
        return (LoginActivity)runner.startActivitySync(new Intent(c,LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
    static int run(Instrumentation runner)throws Exception {
        checks=0;Context c=runner.getTargetContext();SharedPreferences p=RecoveryWorker.prefs(c);
        LoginActivity.SessionProbe original=LoginActivity.sessionProbe;LoginActivity[] active={null};
        CountDownLatch release=new CountDownLatch(1);
        try {
            p.edit().clear().putInt("control_version",7).putBoolean("auto_revive",false).commit();
            long generation=LoginActivity.manualLoginGeneration;
            LoginActivity.sessionProbe=context->true;
            LoginActivity valid=open(runner,c);active[0]=valid;await(runner,()->valid.completed);
            check(onUi(runner,()->!valid.manualRequested&&valid.web.getUrl()==null),"valid session unnecessarily opened CAS form");
            check(!LoginActivity.manualLoginActive,"read-only session check blocked automatic renewal");
            runner.runOnMainSync(valid::finish);runner.waitForIdleSync();
            check(LoginActivity.manualLoginGeneration==generation,"closing read-only session check cancelled another login");
            check(!RecoveryWorker.enabled(c),"valid-session check resumed paused registration");

            LoginActivity.sessionProbe=context->{throw new java.io.IOException("network_unavailable");};
            LoginActivity offline=open(runner,c);active[0]=offline;
            await(runner,()->offline.status.getText().toString().contains("暂时无法核对"));
            check(onUi(runner,()->!offline.manualRequested&&!offline.completed),"network error forced a password form");
            check(p.getBoolean("session_valid",false),"network error invalidated previously verified session");
            runner.runOnMainSync(offline::finish);runner.waitForIdleSync();

            LoginActivity.sessionProbe=context->{release.await(3,TimeUnit.SECONDS);return true;};
            LoginActivity delayed=open(runner,c);active[0]=delayed;
            runner.runOnMainSync(delayed::openManualPage);release.countDown();Thread.sleep(150);runner.waitForIdleSync();
            check(onUi(runner,()->delayed.manualRequested&&!delayed.completed),"stale probe overrode explicit manual login");
            check(LoginActivity.manualLoginActive,"manual entry failed to own its login gate");
            runner.runOnMainSync(delayed::finish);runner.waitForIdleSync();
            await(runner,()->!LoginActivity.manualLoginActive);
            check(!LoginActivity.manualLoginActive,"closing manual entry left automatic renewal blocked");

            LoginActivity.sessionProbe=context->false;
            LoginActivity expired=open(runner,c);active[0]=expired;await(runner,()->expired.manualRequested);
            check(!RecoveryWorker.enabled(c),"expired-session entry resumed paused registration");
            runner.runOnMainSync(expired::finish);runner.waitForIdleSync();
            await(runner,()->!LoginActivity.manualLoginActive);
            return checks;
        }finally{
            release.countDown();LoginActivity.sessionProbe=original;
            if(active[0]!=null)runner.runOnMainSync(active[0]::finish);
            runner.waitForIdleSync();
        }
    }
}
