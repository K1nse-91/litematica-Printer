public class PawTest {
 enum Pose {PEEK,WAVE}
 static class ModelPart {boolean visible=true; float xRot=-1.49f,yRot,zRot;}
 static class IslandTouch {static boolean press; static boolean pressed(){return press;}}
 static class IslandPlay {static boolean active; static boolean priority(){return false;} static boolean busy(long now){return active;}}
 static class IslandAdvisor {
    enum Kind {PET,WELCOME}
    static Kind cue;
    static boolean is(Kind k){return cue==k;}
    static boolean priority(){return false;}
 }
 static Pose target=Pose.PEEK;
 static float peekWeight=1,interaction,preparedRotY,playOffset;
 static boolean umbrella;
 static Object tool;
 static PawTest preparedRig=new PawTest();
 ModelPart root=new ModelPart();
    private static boolean quietPeek(long now) {
        return target==Pose.PEEK && peekWeight>=.97f && interaction<=.02f
                && !IslandTouch.pressed() && !IslandPlay.busy(now)
                && !IslandAdvisor.is(IslandAdvisor.Kind.PET) && !IslandPlay.priority()
                && !IslandAdvisor.is(IslandAdvisor.Kind.WELCOME)
                && Math.abs(preparedRotY)<6f && Math.abs(preparedRig.root.zRot)<.05f
                && Math.abs(playOffset)<.4f;
    }

    private static boolean restingPaw(ModelPart arm,boolean left) {
        if(left ? umbrella : tool!=null)return false;
        return arm.visible && Math.abs(arm.xRot+1.49f)<.11f && Math.abs(arm.yRot)<.08f
                && Math.abs(arm.zRot-(left?.08f:-.08f))<.08f;
    }


 public static void main(String[] args){
    ModelPart left=new ModelPart(),right=new ModelPart();
    left.zRot=.08f;right.zRot=-.08f;
    for(int i=0;i<360;i++){
        left.xRot=right.xRot=-1.49f+.05f*(float)Math.sin(i);
        preparedRotY=2*(float)Math.cos(i);
        assert quietPeek(i)&&restingPaw(left,true)&&restingPaw(right,false);
    }
    umbrella=true;assert !restingPaw(left,true)&&restingPaw(right,false);
    umbrella=false;right.xRot=-1.96f;assert restingPaw(left,true)&&!restingPaw(right,false);
    left.zRot=1.2f;assert !restingPaw(left,true);
    IslandTouch.press=true;assert !quietPeek(0);IslandTouch.press=false;
    IslandPlay.active=true;assert !quietPeek(0);IslandPlay.active=false;
    IslandAdvisor.cue=IslandAdvisor.Kind.PET;assert !quietPeek(0);IslandAdvisor.cue=null;
    interaction=.03f;assert !quietPeek(0);interaction=0;
    preparedRotY=65;assert !quietPeek(0);preparedRotY=0;
    preparedRig.root.zRot=.2f;assert !quietPeek(0);preparedRig.root.zRot=0;
    playOffset=-2;assert !quietPeek(0);playOffset=0;
    peekWeight=.85f;assert !quietPeek(0);peekWeight=1;
    target=Pose.WAVE;assert !quietPeek(0);
    System.out.println("PEEK guard PASS");
 }
}
