package cn.local.jxda.assistant;

/** Single-account, sequential submission state machine. No network, gestures or UI selectors. */
public final class EnrollmentEngine {
    public enum State { DISCOVERED, WAITING, REVIEW, BLOCKED, PAUSED, READY, SUBMITTING, UNCERTAIN, SUCCEEDED, REJECTED }
    public enum Verdict { REGISTERED, REJECTED, UNKNOWN }
    public static final class Activity {
        public String accountKey,eventKey;
        public long openAt,closeAt,startAt,endAt,observedAt;
        public boolean loggedIn,qualificationVerified,freeVerified,extraRequirementsVerified;
        public boolean challenge,full,alreadyRegistered,requiresNewAgreement,knownPenaltyOrIrreversible;
    }
    public static final class Record {
        public final State state; public final int checks; public final long nextCheckAt;
        public Record(State s,int c,long next){state=s;checks=c;nextCheckAt=next;}
    }
    public static final class Proof {
        public final String accountKey,eventKey; public final Verdict verdict;
        public Proof(String a,String e,Verdict v){accountKey=a;eventKey=e;verdict=v;}
    }
    public interface Ledger {
        boolean bindAccount(String accountKey);
        Record read(String accountKey,String eventKey);
        boolean claim(String accountKey,String eventKey,long nextCheckAt);
        void finish(String accountKey,String eventKey,Record record);
        void audit(String accountKey,String eventKey,String code);
    }
    public interface PagePort {
        // Implementations MUST recheck foreground page, account, event and unique button immediately before click.
        // This project has not yet validated a live phone implementation. No coordinate fallbacks.
        void submitOnce(Activity a) throws Exception;
        // Only a fresh normal page for the same account+event is accepted, never HTTP200 or a toast alone.
        Proof readResult(Activity a) throws Exception;
    }
    private final Ledger ledger;
    public EnrollmentEngine(Ledger l){ledger=l;}
    public static boolean validKey(String key){return key!=null&&key.matches("[0-9a-f]{64}");}
    public State evaluate(Activity a,long now){
        if(!validKey(a.accountKey)||!validKey(a.eventKey)||!a.loggedIn||a.challenge)return State.PAUSED;
        if(a.observedAt>now||now-a.observedAt>60000)return State.PAUSED;
        if(a.openAt>=a.closeAt||a.startAt>=a.endAt||a.closeAt>a.endAt)return State.BLOCKED;
        if(a.alreadyRegistered)return State.SUCCEEDED;
        if(a.full||now>=a.closeAt)return State.BLOCKED;
        if(!a.qualificationVerified||!a.freeVerified||!a.extraRequirementsVerified
            ||a.requiresNewAgreement||a.knownPenaltyOrIrreversible)return State.REVIEW;
        if(now<a.openAt)return State.WAITING;
        return State.READY;
    }
    public synchronized State cycle(Activity a,long now,boolean enabled,boolean adapterVerified,PagePort page){
        if(!validKey(a.accountKey)||!validKey(a.eventKey))return State.PAUSED;
        if(!ledger.bindAccount(a.accountKey)){ledger.audit(a.accountKey,a.eventKey,"account_changed");return State.PAUSED;}
        Record previous=ledger.read(a.accountKey,a.eventKey);
        if(previous!=null){
            if(previous.state==State.SUCCEEDED||previous.state==State.REJECTED)return previous.state;
            if(!enabled)return previous.state;
            if(previous.state==State.SUBMITTING||previous.state==State.UNCERTAIN){
                if(!a.loggedIn||a.challenge||!adapterVerified||page==null)return State.PAUSED;
                if(now<previous.nextCheckAt||previous.checks>=5)return State.UNCERTAIN;
                return reconcile(a,now,previous.checks,page);
            }
        }
        State decision=evaluate(a,now);
        ledger.audit(a.accountKey,a.eventKey,decision.name());
        if(decision!=State.READY)return decision;
        if(!enabled||!adapterVerified||page==null)return State.READY;
        // Commit a unique persistent claim BEFORE calling the UI adapter, even if click later times out.
        if(!ledger.claim(a.accountKey,a.eventKey,now+30000))return State.UNCERTAIN;
        ledger.audit(a.accountKey,a.eventKey,"submission_claimed");
        try{page.submitOnce(a);}catch(Exception ignored){/* Unknown outcome: never click again. */}
        return reconcile(a,now,0,page);
    }
    private State reconcile(Activity a,long now,int checks,PagePort page){
        Verdict verdict=Verdict.UNKNOWN;
        try{
            Proof proof=page.readResult(a);
            if(proof!=null&&a.accountKey.equals(proof.accountKey)&&a.eventKey.equals(proof.eventKey))verdict=proof.verdict;
        }catch(Exception ignored){/* Do not retain raw page, exception or credentials. */}
        State state=verdict==Verdict.REGISTERED?State.SUCCEEDED:verdict==Verdict.REJECTED?State.REJECTED:State.UNCERTAIN;
        int nextChecks=checks+1;
        long delay=Math.min(900000L,30000L*(1L<<Math.min(checks,5)));
        ledger.finish(a.accountKey,a.eventKey,new Record(state,nextChecks,now+delay));
        ledger.audit(a.accountKey,a.eventKey,state.name());
        return state;
    }
    public static String message(State state){
        switch(state){
            case WAITING:return "活动已发布，尚未开放报名；等待开放时间。";
            case READY:return "已进入报名窗口；尚未确认报名成功。";
            case SUCCEEDED:return "已在同一账号、同一活动的页面回查报名成功。";
            case REJECTED:return "报名未成功，已停止重试。";
            case SUBMITTING:case UNCERTAIN:return "报名结果待确认；不会重复提交，请查看该活动报名状态。";
            case PAUSED:return "需要你操作：请检查登录、验证码或账号，程序已暂停提交。";
            case REVIEW:return "需要核对资格、费用、附加手续或处罚条款；尚未报名。";
            case BLOCKED:return "当前活动不满足报名条件，未提交。";
            default:return "发现活动；尚未报名。";
        }
    }
}
