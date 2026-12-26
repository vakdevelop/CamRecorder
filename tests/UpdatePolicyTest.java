package dev.vakdeveloper.camrecorder;

import static dev.vakdeveloper.camrecorder.UpdatePolicy.accepts;

public class UpdatePolicyTest {
    public static void main(String[] args) {
        long now=3*UpdatePolicy.DAY;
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
