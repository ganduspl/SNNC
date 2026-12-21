package pl.gandus.snnc.cars;
import static pl.gandus.snnc.cars.FuelRules.*;
public class FuelRulesTest {
  public static void main(String[] args){
    int checks=0;
    for(int chance=0;chance<=100;chance++){
      int hits=0;for(int roll=0;roll<100;roll++)if(detected(chance,roll))hits++;
      if(hits!=chance)throw new AssertionError("chance "+chance);checks++;
    }
    for(CarRules.Model m:CarRules.Model.values()){
      if(m.scooter()){for(Grade g:Grade.values())if(compatible(m,g))throw new AssertionError("EV");continue;}
      if(compatible(m,Grade.PB95)!=!diesel(m)||compatible(m,Grade.PB98)!=!diesel(m)||compatible(m,Grade.DIESEL)!=diesel(m))throw new AssertionError("fuel compatibility "+m);
      if(amount(m.tank,m.tank)!=0||amount(0,m.tank)!=1||Math.abs(amount(m.tank-.2,m.tank)-.2)>.00001)throw new AssertionError("tank limit");
      checks+=6;
    }
    if(cost(1,8)!=8||cost(.2,8)!=2||cost(0,8)!=0||penalty(8,250)!=258)throw new AssertionError("charge");
    System.out.println("FuelRulesTest OK: "+(checks+4)+" checks");
  }
}
