package pl.gandus.snnc.cars;
import static pl.gandus.snnc.cars.CarRules.*;
public class CarRulesTest {
  public static void main(String[] args){
    int checks=0;
    for(Model m:Model.values()){
      double base=accelerationFor(m,100);
      if(Math.abs(base-m.acceleration*1.10)>1e-8||Math.abs(accelerationFor(m,115)-base*1.15)>1e-8
         ||accelerationFor(m,0)!=base*.5||accelerationFor(m,300)!=2*base)throw new AssertionError(m);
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
    if(damage(80)>25||damage(10)<1)throw new AssertionError("Impact");
    double v=0;
    for(int t=0;t<100;t++)v=drive(v,1,false,145,7,true);
    if(v<25||v>36)throw new AssertionError("Gradual acceleration "+v);
    double coast=v;for(int t=0;t<20;t++)coast=drive(coast,0,false,145,7,true);
    if(coast<v-3||coast>=v)throw new AssertionError("Coasting "+coast);
    double empty=v;for(int t=0;t<20;t++)empty=drive(empty,1,false,145,7,false);
    if(Math.abs(empty-coast)>.0001)throw new AssertionError("Unoccupied propulsion");
    double brake=v;for(int t=0;t<20;t++)brake=drive(brake,0,true,145,7,true);
    if(brake>=coast-10)throw new AssertionError("Handbrake");
    double reverse=10;for(int t=0;t<8;t++)reverse=drive(reverse,-1,false,145,7,true);
    if(reverse!=0)throw new AssertionError("Brake before reversing "+reverse);
    for(int t=0;t<3000;t++)reverse=drive(reverse,-1,false,145,7,true);
    if(reverse != -24)throw new AssertionError("Reverse cap");
    double top=0;for(int t=0;t<10000;t++)top=drive(top,1,false,180,8,true);
    if(top!=180)throw new AssertionError("Top speed");
    if(steering(0,1)!=0||steering(30,1)>=0||steering(-30,1)<=0||steering(30,0)!=0)throw new AssertionError("Steering");
    if(!rectanglesOverlap(0,0,0,1,2,0,3.8,0,1,2)||rectanglesOverlap(0,0,0,1,2,0,4.2,0,1,2)||!rectanglesOverlap(0,0,90,1,2,2.4,0,0,1,2))throw new AssertionError("Vehicle collision bounds");
    double loose=0,tight=0;
    for(int t=0;t<25;t++){loose=slip(loose,65,1,true,0);tight=slip(tight,65,1,true,3);}
    if(loose!=36||tight!=21||slip(0,0,1,true,0)!=0||slip(0,-35,1,true,0)!=0||slip(0,60,-1,true,0)>=0)throw new AssertionError("drift");
    for(int t=0;t<10;t++){loose=slip(loose,65,0,false,0);tight=slip(tight,65,0,false,3);}
    double drift=0;
    for(int i=0;i<30;i++)drift=slip(drift,65,1,true,-2);
    if(Math.abs(drift-46)>.001||Math.abs(steering(50,1))<1.8)throw new AssertionError("drift setup");
    for(int i=0;i<40;i++)drift=slip(drift,65,0,false,-2);
    if(drift<17||drift>19)throw new AssertionError("drift duration");
    for(int i=0;i<30;i++)drift=slip(drift,65,0,false,-2);
    if(drift!=0)throw new AssertionError("drift end");
    if(tight!=0||loose<=0)throw new AssertionError("grip recovery");
    System.out.println("CarRulesTest OK: "+(checks+18)+" checks");
  }
}
