#version 330
uniform sampler2D Sampler0;
in vec2 localUV;
in vec4 optical;
out vec4 fragColor;

vec3 scene(vec2 uv) {
    return textureLod(Sampler0,clamp(uv,vec2(0.0),vec2(1.0)),0.0).rgb;
}
void main() {
    vec2 pixel=1.0/vec2(textureSize(Sampler0,0));
    vec2 axis=vec2(dFdx(localUV.x),dFdy(localUV.y));
    vec2 size=1.0/max(abs(axis),vec2(1e-6));
    vec2 p=(localUV-0.5)*size;
    float radius=min(size.y*optical.g,0.5*min(size.x,size.y));
    vec2 q=abs(p)-size*0.5+radius;
    vec2 corner=max(q,vec2(0.0));
    float d=length(corner)+min(max(q.x,q.y),0.0)-radius;
    vec2 N=sign(p)*(length(corner)>0.0001 ? corner/max(length(corner),0.0001)
                                : (q.x>q.y ? vec2(1,0) : vec2(0,1)));
    float coverage=1.0-smoothstep(-0.55,0.55,d);
    float shadow=0.27*exp(-max(0.0,d-1.15*N.y)*0.66);
    if(d>=0.55) {
        fragColor=vec4(0.018,0.03,0.055,shadow*optical.a);
        return;
    }
    float crystal=optical.r;
    float depth=max(0.0,-d);
    float wall=1.0-smoothstep(0.0,min(9.5,radius),depth);
    vec2 normalUV=N*sign(axis)*pixel;
    vec2 uv=gl_FragCoord.xy*pixel-normalUV*wall*wall*mix(5.1,7.4,crystal);
    vec2 spread=pixel*mix(3.45,1.85,crystal);
    vec3 glass=scene(uv)*2.0;
    // Two interleaved rings, with the inner samples rotated by 45 degrees.
    for(int i=0;i<8;i++){
        float a=float(i)*0.7853981634;
        glass+=scene(uv+vec2(cos(a),sin(a))*spread*((i%2)==0?1.0:0.56));
    }
    glass*=0.1;
    if(wall>0.001){
        vec2 drift=normalUV*mix(0.78,1.32,crystal)*wall;
        glass.rb=mix(glass.rb,vec2(scene(uv+drift).r,scene(uv-drift).b),0.52*wall);
    }
    float luminance=dot(glass,vec3(.2126,.7152,.0722));
    vec3 tint=mix(vec3(14,17,23),vec3(240,248,255),crystal)/255.0;
    vec3 col=mix(glass,tint,mix(.61,.19,crystal));
    // Compress glare in the centre; glyphs get their own dark shadow in the GUI pass.
    col*=1.0-crystal*.23*smoothstep(.54,1.0,luminance)*(1.0-wall);
    col*=1.0-mix(.30,.18,crystal)*exp(-abs(depth-2.6)*.62);
    col+=vec3(.034,.042,.055)*pow(clamp(1.0-localUV.y,0.0,1.0),6.0);
    float angle=.87+.34*sin(optical.b*3.14159265);
    vec2 light=vec2(cos(angle),sin(angle));
    float gleam=pow(abs(dot(N,light)),3.4);
    float top=max(0.0,-N.y);
    float rim=1.0-smoothstep(.24,1.36,depth);
    float second=exp(-abs(depth-3.2)*1.7);
    vec3 prism=.5+.5*cos(vec3(0,2.1,4.2)+N.x*3.2+N.y*1.9+optical.b*.9);
    float spec=mix(.15+.40*gleam,.36+.32*gleam+.24*top,crystal);
    col=mix(col,vec3(.99,1.0,1.0),rim*spec+second*(.035+.23*crystal)*(.35+.65*top));
    col+=(prism-.5)*wall*mix(.085,.19,crystal)*(.22+.78*abs(N.x));
    float alpha=coverage+shadow*(1.0-coverage);
    fragColor=vec4(clamp(col,0.0,1.0)*coverage/max(.001,alpha),alpha*optical.a);
}
