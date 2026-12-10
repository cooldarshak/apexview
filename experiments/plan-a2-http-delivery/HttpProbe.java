package app.grandvisor;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
public class HttpProbe {
    static void check(boolean value,String detail){if(!value)throw new AssertionError(detail);}
    static void field(DataOutputStream out,byte[] value)throws Exception{
        out.writeInt(value.length);out.write(value);
    }
    static byte[] roots(Path ca)throws Exception{
        var bytes=new ByteArrayOutputStream();
        var out=new DataOutputStream(bytes);out.writeInt(1);field(out,Files.readAllBytes(ca));return bytes.toByteArray();
    }
    static byte[] request(String url)throws Exception{
        var bytes=new ByteArrayOutputStream();
        var out=new DataOutputStream(bytes);field(out,url.getBytes(StandardCharsets.UTF_8));out.writeInt(0);return bytes.toByteArray();
    }
    public static void main(String[] args)throws Exception{
        byte[] certs=roots(Path.of(args[0]));
        int total=4*1024*1024;
        // Hold admitted synthetic GET responses open. Optional pressure
        // must refuse pre-wire while both reserved selected lanes still work.
        check(NativePlanRHttp.prepare(1,certs),"prepare optional limit");
        byte[] probe=request("https://127.0.0.1:"+Integer.parseInt(args[1])+"/health");
        long[] held=new long[12];
        try{
            for(int i=0;i<10;i++){
                held[i]=NativePlanRHttp.openWithRole(1,probe,false,0,-1,true);
                check(held[i]>0,"optional slot "+i);
            }
            check(NativePlanRHttp.openWithRole(1,probe,false,0,-1,true)==-4,"optional pressure");
            for(int i=10;i<12;i++){
                held[i]=NativePlanRHttp.openWithRole(1,probe,false,0,-1,false);
                check(held[i]>0,"reserved selected slot "+i);
            }
            check(NativePlanRHttp.close(held[0]),"retire optional");
            held[0]=0;
            check(NativePlanRHttp.openWithRole(1,probe,false,0,-1,true)==-4,"reserve remains protected");
        }finally{for(long h:held)if(h>0)check(NativePlanRHttp.close(h),"retire selected/optional");}
        NativePlanRHttp.retire();
        System.out.println("PASS optional pressure preserves two mandatory native slots");
        for(int protocol=1;protocol<=3;protocol++){
            check(NativePlanRHttp.prepare(protocol,certs),"prepare "+protocol);
            long h=NativePlanRHttp.open(protocol,request("https://127.0.0.1:"+Integer.parseInt(args[1])+"/fixture/per-stream"),false,0,-1);
            check(h>0,"open "+protocol+" handle="+h);
            var meta=new DataInputStream(new ByteArrayInputStream(NativePlanRHttp.metadata(h)));
            check(meta.readInt()==200,"status");
            check(meta.readLong()==total,"length");
            String actual=new String(meta.readNBytes(meta.readInt()),StandardCharsets.UTF_8);
            check(actual.equals(new String[]{"http/1.1","h2","h3"}[protocol-1]),"actual "+actual);
            byte[] target=new byte[65543];
            int received=0;
            try{
                check(NativePlanRHttp.read(h,target,8,65536)==-1,"invalid extent");
                while(received<total){
                    Arrays.fill(target,(byte)0x7f);
                    int n=NativePlanRHttp.read(h,target,7,Math.min(65536,(received%3==0?12345:65536)));
                    check(n>0,"read "+n);
                    check(target[0]==0x7f&&target[6]==0x7f&&target[7+n-1]==(byte)((received+n-1)%251),"boundaries");
                    if(7+n<target.length)check(target[7+n]==0x7f,"write overflow");
                    for(int i=0;i<n;i++)check(target[7+i]==(byte)((received+i)%251),"byte mismatch "+(received+i));
                    received+=n;
                }
                check(NativePlanRHttp.read(h,target,0,5)==-5,"EOF");
            }finally{check(NativePlanRHttp.close(h),"close");}
            check(NativePlanRHttp.metrics(protocol)[3]==total,"delivery count");
            NativePlanRHttp.retire();
            System.out.println("PASS protocol="+actual+" exactBytes="+received);
        }
    }
}
