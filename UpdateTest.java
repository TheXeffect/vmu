package com.xue.xvmu;
public class UpdateTest {
 public static void main(String[] args){
  int[] current=UpdateChecker.parseDottedVersion("1.4");
  assert UpdateChecker.compareDotted(current,UpdateChecker.parseDottedVersion("v1.4.0"))==0;
  assert UpdateChecker.compareDotted(current,UpdateChecker.parseDottedVersion("1.10"))<0;
  assert UpdateChecker.compareDotted(current,UpdateChecker.parseDottedVersion("v1.3"))>0;
  System.out.println("PASS update versions");
 }
}
