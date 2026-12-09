package com.jarvislink.mobile;

final class TrustedReceiptSmoke {
    private static final String PIN="a".repeat(64), TOKEN="b".repeat(64);
    private static String receipt(String type,String host,String port){
        return type+":"+host+":"+port+":"+PIN+":"+TOKEN;
    }
    private static void require(boolean value){if(!value)throw new AssertionError();}
    private static void reject(String raw){
        try{Laptop.fromCode(raw);throw new AssertionError("Accepted invalid receipt");}
        catch(IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception {
        Laptop trusted=Laptop.resolveCode(receipt("FRIDAY-TRUST1","100.64.10.2","8765"));
        require(trusted.isTrusted()&&trusted.isMesh());
        require(trusted.sameEndpoint(Laptop.fromCode(receipt("FRIDAY-TRUST1","100.64.10.2","8765"))));
        require(!trusted.sameEndpoint(Laptop.fromCode(receipt("FRIDAY-TRUST1","100.127.10.3","8765"))));
        Laptop oldMesh=Laptop.resolveCode(receipt("FRIDAY-MESH1","100.64.10.2","8765"));
        require(oldMesh.isMesh()&&!oldMesh.isTrusted());
        Laptop lan=Laptop.fromCode(receipt("JARVIS1","192.168.10.2","8765"));
        require(!lan.isMesh()&&!lan.isTrusted());
        for(String ip:new String[]{"100.63.10.2","100.128.10.2","192.168.10.2","8.8.8.8","100.064.10.2","100.64.256.2","100.64.1.2.invalid"})
            reject(receipt("FRIDAY-TRUST1",ip,"8765"));
        reject(receipt("FRIDAY-TRUST1","100.64.1.2","8766"));
        reject(receipt("FRIDAY-TRUST1","100.64.1.2","08765"));
        reject(receipt("FRIDAY-TRUST1","100.64.1.2","8765").replace(TOKEN,"123"));
        reject(receipt("JARVIS1","100.64.10.2","8765"));
        System.out.println("Remembered receipt range, port, pin/token, and legacy pairing checks passed.");
    }
}
