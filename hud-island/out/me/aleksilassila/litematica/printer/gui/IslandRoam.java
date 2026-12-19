package me.aleksilassila.litematica.printer.gui;

import java.util.concurrent.ThreadLocalRandom;

/** Coordinates are relative to the live capsule, in unscaled GUI units. */
final class IslandRoam {
    float x,goal,walk,turn,look,stride;
    private float limit,delay=7,speed=22,peek;
    private boolean moving;
    static int left(float center,int width,int screenWidth) {
        return Math.clamp(Math.round(center-width*.5f),0,Math.max(0,screenWidth-width));
    }
    void place(float position){
        moving=false;goal=x=position;peek=walk=turn=0;delay=7;
    }
    void step(float width,float dt,boolean auto,boolean pause,boolean home) {
        float edge=Math.max(0,width*.5f-24);
        // Contract in normalised coordinates during the eased close, never clamp a stationary foot late.
        if(edge<limit && limit>0){ x*=edge/limit; goal*=edge/limit; }
        limit=edge;
        peek=Math.max(0,peek-dt);
        if(home) {goal=0;moving=false;peek=0;}
        else if(!auto){goal=x;moving=false;peek=0;}
        else if(!pause && !moving && edge>=5 && (delay-=dt)<=0) {
            var r=ThreadLocalRandom.current();
            goal=r.nextFloat(-edge,edge);
            if(Math.abs(goal-x)<Math.min(edge*.7f,24)) goal=x>0?-edge:edge;
            speed=r.nextFloat(18,26);
            moving=true;
        }
        float delta=goal-x;
        boolean go=!pause && Math.abs(delta)>.01f;
        float ease=1-(float)Math.exp(-dt*12);
        walk+=((go?1:0)-walk)*ease;
        turn+=((go?Math.signum(delta)*69:0)-turn)*ease;
        if(go) {
            float dist=Math.min(Math.abs(delta),(home||!auto?92:speed)*dt*walk);
            x+=Math.copySign(dist,delta);
            stride=(stride+dist*.53f)%6.283185f;
        }
        if(moving && Math.abs(goal-x)<=.01f){
            moving=false;
            delay=ThreadLocalRandom.current().nextFloat(6,14);
            if(Math.abs(x)>.78*edge && ThreadLocalRandom.current().nextBoolean())peek=2;
        }
        look+=((peek>0&&!pause?1:0)-look)*ease;
    }
}
