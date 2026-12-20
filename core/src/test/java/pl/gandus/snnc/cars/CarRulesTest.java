package pl.gandus.snnc.cars;
import static pl.gandus.snnc.cars.CarRules.*;
public class CarRulesTest {
  public static void main(String[] args){
    int checks=0;
    for(Model m:Model.values()){
      if(m.price<=0||m.tank<=0||m.speed<=0)throw new AssertionError(m);
      if(fuel(m.tank,1000,16)!=Math.max(0,m.tank-16))throw new AssertionError("Fuel");
      if(fuel(1,1000,16)!=0||fuel(1,0,16)!=1)throw new AssertionError("Fuel bounds");
      if(cost(m.tank,8)!=m.tank*8||cost(0,8)!=0||cost(.1,8)!=1)throw new AssertionError("Cost");
      if(movementAttribute(m.speed,100)<=movementAttribute(m.speed,20)||movementAttribute(m.speed,100)>.6)throw new AssertionError("Speed");
      checks+=8;
    }
    if(canDrive(0,100)||canDrive(1,0)||!canDrive(1,100))throw new AssertionError("Disabled vehicle");
    if(accelerate(.06,.3,.008)<=.06||accelerate(.3,.06,.008)>=.3)throw new AssertionError("Acceleration");
    double speed=.06;for(int n=0;n<100;n++)speed=accelerate(speed,.35,.008);
    if(speed!=.35)throw new AssertionError("Overshoot");
    if(damage(80)>18||damage(10)<1)throw new AssertionError("Impact");
    System.out.println("CarRulesTest OK: "+(checks+7)+" checks");
  }
}
