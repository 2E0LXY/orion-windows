package uk.community.orion;

final class Theme {
 static int bg=0xff171d28,panel=0xff293344,text=0xfff1f5f9,sub=0xffb9c6da,accent=0xff8ab4ff,icon=0xffdce5f4;
 static final String[] NAMES={"Dark","Light","AMOLED black","Midnight blue","Forest"};
 private static final int[][] P={
  {0xff171d28,0xff293344,0xfff1f5f9,0xffb9c6da,0xff8ab4ff,0xffdce5f4},
  {0xfff4f6fa,0xffe1e7f0,0xff1b2230,0xff4a5568,0xff1a56c4,0xff2b3445},
  {0xff000000,0xff16181d,0xffffffff,0xffa9b1c0,0xff8ab4ff,0xffe6ecf7},
  {0xff0b1630,0xff1a2a52,0xffeef3ff,0xffa8b8dc,0xff7fb0ff,0xffdce8ff},
  {0xff12201a,0xff203a2d,0xffeef7f1,0xffa9c4b4,0xff7bd9a0,0xffd8efe0}};
 static void apply(int i){if(i<0||i>=P.length)i=0;int[] c=P[i];bg=c[0];panel=c[1];text=c[2];sub=c[3];accent=c[4];icon=c[5];}
}
