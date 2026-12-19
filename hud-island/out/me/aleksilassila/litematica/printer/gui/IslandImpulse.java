package me.aleksilassila.litematica.printer.gui;

/** Exact solution of a unit-mass underdamped oscillator, independent of frame rate. */
final class IslandImpulse {
    static final class Spring {
        final double drag,omega;
        double x,v;
        Spring(double stiffness,double damping){
            drag=damping*.5;omega=Math.sqrt(stiffness-drag*drag);
        }
        void add(double dv){v=Math.clamp(v+dv,-15,15);}
        void step(double dt){
            if(Math.abs(x)+Math.abs(v)<.00001){x=v=0;return;}
            double decay=Math.exp(-drag*dt),c=Math.cos(omega*dt),s=Math.sin(omega*dt);
            double b=(v+drag*x)/omega;
            v=decay*(v*c-(omega*x+drag*b)*s);
            x=decay*(x*c+b*s);
        }
        float get(){return (float)x;}
    }
    final Spring tilt=new Spring(226,14),yaw=new Spring(186,15),pitch=new Spring(240,16),
            sway=new Spring(190,15),squash=new Spring(225,17),kick=new Spring(260,14);
    private final Spring[] all={tilt,yaw,pitch,sway,squash,kick};
    private double second=-1;
    void hit(double x,double y){
        int dir=x<0?1:-1;
        if(y<.28){squash.add(10);pitch.add(6);}
        else if(y<.52){tilt.add(dir*8);yaw.add(-dir*6);pitch.add(-3);}
        else if(y<.78){sway.add(dir*5);tilt.add(-dir*2);}
        else {kick.add(13);sway.add(dir*1.9);second=.215;}
    }
    void step(double dt){
        if(second>=0 && second<=dt){
            for(var s:all)s.step(second);
            kick.add(-11);
            dt-=second;
            second=-1;
        }else if(second>=0)second-=dt;
        for(var s:all)s.step(dt);
    }
}
