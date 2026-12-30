package dev.vakdeveloper.camrecorder;

public class SpeedReadingTest {
    private static void expect(int actual,int expected) {
        if (actual!=expected) throw new AssertionError(actual+" vs "+expected);
    }
    public static void main(String[] args) {
        SpeedReading speed=new SpeedReading();
        expect(speed.kmh(1),-1);
        if(speed.stationary(1)) throw new AssertionError("unknown speed");
        speed.accept("0.2",2,true);
        expect(speed.kmh(2),0);
        if(speed.stationary(2)) throw new AssertionError("rounded speed");
        speed.accept(" 42.6 ",100,false);
        expect(speed.kmh(200),43);
        speed.accept("42.60",1900,false);
        expect(speed.kmh(2100),-1);
        speed.accept("42.6",2300,true);
        expect(speed.kmh(2300),43);
        for (int i=3000;i<=10000;i+=500) speed.accept("0",i,true);
        expect(speed.kmh(11000),0);
        if(!speed.stationary(11000) || speed.stationary(12000)) throw new AssertionError("fresh zero required");
        expect(speed.kmh(12000),-1);
        for (String invalid:new String[]{null,"","waiting","NaN","-1","Infinity","220.1"}) {
            speed.accept("220",13000,true);
            expect(speed.kmh(13000),220);
            speed.accept(invalid,13100,true);
            expect(speed.kmh(13100),-1);
        }
        speed.accept("1.5",14000,true);
        speed.reset();
        expect(speed.kmh(14001),-1);
        if (!SpeedReading.label(0,false).equals("0 км/ч") ||
            !SpeedReading.label(-1,true).equals("— km/h")) throw new AssertionError();
        System.out.println("Speed reading OK");
    }
}
