package dev.vakdeveloper.camrecorder;

import static dev.vakdeveloper.camrecorder.UpdatePolicy.accepts;

public class UpdatePolicyTest {
    public static void main(String[] args) {
        long now=3*UpdatePolicy.DAY;
        UpdatePolicy.Schedule plan=new UpdatePolicy.Schedule();
        plan.start(true,true,now,now);
        if(plan.next(false,true,true)!=0) throw new AssertionError("offline");
        plan.reconnected(now+40000);
        if(plan.next(true,true,false)!=now+50000) throw new AssertionError("beta launch");
        long t=now+50000;
        for(int delay:new int[]{30000,60000,180000,300000,900000,900000}) {
            plan.complete(true,false,t);
            t+=delay;
            if(plan.next(true,true,true)!=t) throw new AssertionError("retry "+delay);
        }
        plan.reconnected(t-60000);
        if(plan.next(true,true,true)!=t-50000) throw new AssertionError("online again");
        plan.complete(true,true,t);
        if(plan.next(true,true,false)!=0 || plan.next(true,true,true)!=t+3600000)
            throw new AssertionError("hourly only during trip");
        plan.start(true,true,t,t+100);
        if(plan.next(true,true,true)!=t+10100) throw new AssertionError("new trip");
        plan.start(false,true,t,t+100);
        if(plan.next(true,false,false)!=t+86400000) throw new AssertionError("stable launch");
        plan.complete(false,false,t+86400000);
        if(plan.next(true,false,false)!=t+86430000) throw new AssertionError("reset backoff");
        plan.complete(false,true,t+86430000);
        if(plan.next(true,false,false)!=t+86430000+86400000) throw new AssertionError("stable success");
        if(UpdatePolicy.due(false,true,0,now) || UpdatePolicy.due(false,false,0,now) ||
                UpdatePolicy.due(true,false,now-UpdatePolicy.DAY+1,now) ||
                !UpdatePolicy.due(true,false,now-UpdatePolicy.DAY,now) ||
                !UpdatePolicy.due(true,true,now,now) ||
                !UpdatePolicy.due(true,false,now+1000,now) ||
                !UpdatePolicy.matchesInstall("v2","v2",1,2) ||
                UpdatePolicy.matchesInstall("v2","v1",1,2) ||
                UpdatePolicy.matchesInstall("v2","v2",1,1) ||
                UpdatePolicy.matchesInstall("","",1,2)) throw new AssertionError("schedule or replacement");
        String stable="1.1.0", beta="1.2.0-beta.1";
        if (!accepts(31,"1.1.0-beta.1",32,stable,false) ||
            !accepts(32,stable,32,beta,true) ||
            !accepts(32,beta,32,stable,false) ||
            !accepts(32,beta,32,beta+"0",true) ||
            accepts(32,beta+"0",32,beta,true) ||
            accepts(32,stable,32,stable,true) ||
            accepts(32,stable,33,beta,false) ||
            accepts(32,beta,30,"1.0.1",false)) throw new AssertionError();
        if (!UpdatePolicy.selectable(32,32,"1.1.0-beta.1") ||
            UpdatePolicy.selectable(32,31,"1.1.0-beta.1") ||
            UpdatePolicy.selectable(32,32,"1.1.0")) throw new AssertionError();
        if (!accepts(32,"1.1.0",33,"1.2.0",false) ||
            !accepts(32,"1.2.0-beta.11",33,"1.2.0",false) ||
            accepts(33,"1.2.0",32,"1.2.0-beta.11",true) ||
            accepts(33,"1.2.0",33,"1.2.0",false)) throw new AssertionError("1.2.0 stable");
        System.out.println("UpdatePolicy OK");
    }
}
