package net.dusmp.phone;

/** The same swatches are available for the case and the interface accent. */
enum PhoneTint {
    BANANA("Banana",0xffeddb8e), GOLD("Gold",0xffefb85f),
    PEACH("Peach",0xffefa78b), ROSE("Rose",0xffdca9bc),
    LILAC("Lilac",0xffb7a4da), SKY("Sky",0xff99c2df),
    MINT("Mint",0xff94d0b7), SAGE("Sage",0xffb5c59d),
    CREAM("Cream",0xffeadfc6), SLATE("Slate",0xffa7b3bd),
    GRAPHITE("Graphite",0xff32343b,true), MIDNIGHT("Midnight",0xff243652,true),
    INDIGO("Indigo",0xff39355c,true), PLUM("Plum",0xff533750,true),
    WINE("Wine",0xff603a44,true), COCOA("Cocoa",0xff523e35,true),
    BRONZE("Bronze",0xff5d4b32,true), OLIVE("Olive",0xff464a32,true),
    PINE("Pine",0xff294c3c,true), DEEP_TEAL("Deep teal",0xff285056,true);
    final String label;
    final int rgb;
    final boolean dark;
    PhoneTint(String label,int rgb){this(label,rgb,false);}
    PhoneTint(String label,int rgb,boolean dark){this.label=label;this.rgb=rgb;this.dark=dark;}
    static PhoneTint parse(String name,PhoneTint fallback){
        try{return valueOf(name);}catch(IllegalArgumentException ex){return fallback;}
    }
}
