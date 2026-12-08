package com.samodmanager.app;
import java.util.*;
public final class CleoOfflineAuditTest {
    public static void main(String[] a){
        byte[] ok={0x7e,7,3,0,0,0x4e,0};
        if(!CleoOfflineAudit.scan(ok).clean())throw new AssertionError("area");
        byte[] bad={0x7e,7,2,0,0,0x4e,0};
        if(CleoOfflineAudit.scan(bad).invalid.size()!=1)throw new AssertionError("bad output");
        byte[] mem={(byte)0xd8,0x0d,3,0,0,4,0,4,4,4,0,0x4e,0};
        if(!CleoOfflineAudit.scan(mem).missing.containsKey(0x0dd8))throw new AssertionError("missing");
        byte[] jump={2,0,1,(byte)0xf5,-1,-1,-1,127,127,127,127,0x4e,0};
        if(!CleoOfflineAudit.scan(jump).clean())throw new AssertionError("jump over data");
        byte[] touch={(byte)0xe0,0x0d,3,0,0,4,5,4,0,0x4e,0};
        if(!CleoOfflineAudit.scan(touch).clean())throw new AssertionError("touch");
        byte[] compare={(byte)0xa3,4,3,2,0,4,0,0x4e,0};
        if(!CleoOfflineAudit.scan(compare).clean())throw new AssertionError("local compare");
        byte[] symbol={(byte)0xd1,0x0d,3,0,0,3,0,0,0x4e,0};
        if(CleoOfflineAudit.scan(symbol).unresolvedCount!=0||!CleoOfflineAudit.scan(symbol).missing.containsKey(0xdd1))throw new AssertionError("symbol audit");
        Map<String,byte[]> pack=new HashMap<>();pack.put("A.csi",mem);pack.put("B.csa",mem);pack.put("C.fxt",new byte[]{65});
        String report=CleoOfflineAudit.report(pack);
        if(!report.contains("0DD8: 2")||!report.contains("2 scripts, 1 FXT"))throw new AssertionError(report);
        System.out.println("PASS: offline SCM audit, operand checks, control flow and aggregate counts");
    }
}
