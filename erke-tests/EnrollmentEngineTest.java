package cn.local.jxda.assistant;
import java.util.*;
import static cn.local.jxda.assistant.EnrollmentEngine.*;
import cn.local.jxda.assistant.EnrollmentEngine.Record;

public final class EnrollmentEngineTest {
    static int n;
    static final String ACCOUNT=String.join("",Collections.nCopies(64,"a")),EVENT=String.join("",Collections.nCopies(64,"b"));
    static void check(boolean value){n++;if(!value)throw new AssertionError("enrollment check "+n);}
    static Activity activity(){Activity a=new Activity();a.accountKey=ACCOUNT;a.eventKey=EVENT;a.openAt=10000;a.closeAt=100000;a.startAt=110000;a.endAt=120000;a.observedAt=20000;a.loggedIn=true;a.qualificationVerified=true;a.freeVerified=true;a.extraRequirementsVerified=true;return a;}
    static final class Memory implements Ledger {
        Map<String,Record> rows=new HashMap<>();String bound;List<String> audit=new ArrayList<>();
        public boolean bindAccount(String a){if(bound==null)bound=a;return bound.equals(a);}
        public Record read(String a,String e){return rows.get(a+e);}
        public boolean claim(String a,String e,long next){if(rows.containsKey(a+e))return false;rows.put(a+e,new Record(State.SUBMITTING,0,next));return true;}
        public void finish(String a,String e,Record r){rows.put(a+e,r);}
        public void audit(String a,String e,String c){audit.add(c);}
    }
    static final class Port implements PagePort {
        int submitted,read;boolean failClick,failRead,wrongProof;Verdict verdict=Verdict.REGISTERED;Memory ledger;
        Port(Memory l){ledger=l;}
        public void submitOnce(Activity a)throws Exception{check(ledger.read(a.accountKey,a.eventKey).state==State.SUBMITTING);submitted++;if(failClick)throw new Exception("SECRET_CANARY");}
        public Proof readResult(Activity a)throws Exception{read++;if(failRead)throw new Exception("SECRET_CANARY");return new Proof(a.accountKey,wrongProof?"different":a.eventKey,verdict);}
    }
    public static void main(String[] args){
        Memory l=new Memory();EnrollmentEngine e=new EnrollmentEngine(l);Port p=new Port(l);Activity a=activity();
        check(e.cycle(a,20000,false,true,p)==State.READY);check(p.submitted==0);
        check(e.cycle(a,20000,true,false,p)==State.READY);check(p.submitted==0);
        check(e.cycle(a,20000,true,true,p)==State.SUCCEEDED);check(p.submitted==1);
        check(e.cycle(a,20000,true,true,p)==State.SUCCEEDED);check(p.submitted==1);check(p.read==1);
        a.accountKey=String.join("",Collections.nCopies(64,"c"));check(e.cycle(a,20000,true,true,p)==State.PAUSED);check(p.submitted==1);
        a=activity();check(e.evaluate(a,10000)==State.PAUSED);a.observedAt=5000;check(e.evaluate(a,5000)==State.WAITING);
        a=activity();a.freeVerified=false;check(e.evaluate(a,20000)==State.REVIEW);
        a=activity();a.qualificationVerified=false;check(e.evaluate(a,20000)==State.REVIEW);
        a=activity();a.extraRequirementsVerified=false;check(e.evaluate(a,20000)==State.REVIEW);
        a=activity();a.knownPenaltyOrIrreversible=true;check(e.evaluate(a,20000)==State.REVIEW);
        a=activity();a.requiresNewAgreement=true;check(e.evaluate(a,20000)==State.REVIEW);
        a=activity();a.challenge=true;check(e.evaluate(a,20000)==State.PAUSED);
        a=activity();a.loggedIn=false;check(e.evaluate(a,20000)==State.PAUSED);
        a=activity();a.full=true;check(e.evaluate(a,20000)==State.BLOCKED);
        a=activity();a.closeAt=9000;check(e.evaluate(a,20000)==State.BLOCKED);
        a=activity();a.observedAt=0;check(e.evaluate(a,100000)==State.PAUSED);
        a=activity();a.observedAt=100000;check(e.evaluate(a,100000)==State.BLOCKED);
        a=activity();a.alreadyRegistered=true;check(e.evaluate(a,20000)==State.SUCCEEDED);
        l=new Memory();e=new EnrollmentEngine(l);p=new Port(l);p.failClick=true;p.failRead=true;a=activity();
        check(e.cycle(a,20000,true,true,p)==State.UNCERTAIN);check(p.submitted==1);
        check(e.cycle(a,21000,true,true,p)==State.UNCERTAIN);check(p.read==1);
        // Simulate process restart: durable ledger is reused and only a result read is permitted.
        e=new EnrollmentEngine(l);p.failRead=false;
        check(e.cycle(a,50000,false,true,p)==State.UNCERTAIN);check(p.read==1);
        check(e.cycle(a,50000,true,true,p)==State.SUCCEEDED);check(p.submitted==1);check(p.read==2);
        check(!l.audit.toString().contains("SECRET_CANARY"));
        l=new Memory();e=new EnrollmentEngine(l);p=new Port(l);p.verdict=Verdict.REJECTED;
        check(e.cycle(activity(),20000,true,true,p)==State.REJECTED);
        check(e.cycle(activity(),90000,true,true,p)==State.REJECTED);check(p.submitted==1);
        l=new Memory();e=new EnrollmentEngine(l);p=new Port(l);p.wrongProof=true;
        check(e.cycle(activity(),20000,true,true,p)==State.UNCERTAIN);check(l.read(ACCOUNT,EVENT).checks==1);
        long now=50000;for(int i=0;i<6;i++){e.cycle(activity(),now,true,true,p);now+=1000000;}
        check(p.read==5);check(p.submitted==1);
        check(message(State.WAITING).contains("尚未开放"));check(message(State.UNCERTAIN).contains("不会重复提交"));check(message(State.REJECTED).contains("未成功"));
        System.out.println("Enrollment engine assertions passed: "+n);
    }
}
