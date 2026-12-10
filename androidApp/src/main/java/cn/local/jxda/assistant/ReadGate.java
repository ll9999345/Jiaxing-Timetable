package cn.local.jxda.assistant;

/** Local event coalescing only; does not refresh the website or poll the network. */
public final class ReadGate {
    private long lastAttempt=-15000;
    private boolean pending=false;
    public long onEvent(long now){
        if(pending)return -1;
        pending=true;
        return Math.max(1000,lastAttempt+15000-now);
    }
    public void begin(long now){pending=false;lastAttempt=now;}
    public void cancel(){pending=false;}
}
