package pl.gandus.snnc.casino;

import org.bukkit.*;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.event.world.EntitiesUnloadEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.event.inventory.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import java.security.SecureRandom;
import java.util.*;
import java.util.logging.Level;
import static pl.gandus.snnc.casino.CasinoMath.Game;

public final class CasinoModule implements Listener {
    private static final String USE="snnc.casino.use",ADMIN="snnc.casino.admin";
    private static final String[] SYMBOLS={"§e★","§6◆","§d●","§a▲","§f■"};
    private final JavaPlugin plugin;private final CasinoVisual visual;private final CasinoWallet wallet;
    private final SecureRandom rng=new SecureRandom();
    private final Map<UUID,Table> tables=new HashMap<>();
    private final Map<UUID,TextDisplay> rankings=new HashMap<>();
    private final Map<UUID,Selection> selections=new HashMap<>();
    private final Map<UUID,Long> clicks=new HashMap<>();
    private final Map<UUID,Long> roundCooldown=new HashMap<>();
    private final Set<UUID> dirtyTables=new HashSet<>();
    private final BukkitTask ticker;private boolean ranksDirty;
    private static final String[] FIELDS={"Czerwone","Czarne","Zero","Numer","Odd • nieparzyste","Even • parzyste","1–12","13–24","25–36","Kolumna 1","Kolumna 2","Kolumna 3","1–18","19–36"};
    private record Line(int choice,int number,int amount){
        String title(){return choice==3?"Numer "+number:choice==14?"Rząd "+(number*3+1)+"–"+(number*3+3):FIELDS[choice];}
    }
    private static final int[] STEP={-1000,-100,-10,0,10,100,1000};
    private static class Chips implements InventoryHolder{
        boolean locked;final Table t;final Selection s;final Inventory inv;
        Chips(Table table,Selection selection){t=table;s=selection;inv=Bukkit.createInventory(this,54,"§8◆ "+t.spec.game().title+" • Stawka");}
        public Inventory getInventory(){return inv;}
        void put(int slot,Material mat,String title,String... lines){
            ItemStack item=new ItemStack(mat);var meta=item.getItemMeta();meta.setDisplayName(title);
            meta.setLore(Arrays.asList(lines));item.setItemMeta(meta);inv.setItem(slot,item);
        }
        void draw(){
            for(int i=0;i<54;i++)put(i,Material.BLACK_STAINED_GLASS_PANE," ");
            for(int i=0;i<7;i++){
                int delta=STEP[i];
                if(delta==0)put(4,Material.GOLD_INGOT,"§6§l"+s.stake+" PLN","§7Kliknij, aby ustawić 10");
                else put(i+1,delta<0?Material.RED_DYE:Material.LIME_DYE,(delta<0?"§c":"§a+")+delta+" PLN");
            }
            if(t.spec.game()==Game.ROULETTE){
                for(int i=0;i<14;i++)put(10+i/7*9+i%7,Material.ORANGE_DYE,"§6"+(i==3?"Numer "+s.number:FIELDS[i]),"§7Kliknij, aby dodać "+s.stake+" PLN");
                for(int i=0;i<12;i++)put(27+i,Material.PAPER,"§f"+new Line(14,i,0).title(),"§7Dodaj • wypłata ×12");
                put(40,Material.HOPPER,"§eDodaj wybór ze stołu",choice(Game.ROULETTE,s));
                put(42,Material.ARROW,"§cCofnij ostatni zakład");
                put(45,Material.BARRIER,"§cWyczyść kupon");
                List<String> info=new ArrayList<>();for(Line l:s.lines)info.add("§f"+l.title()+" §6"+l.amount+" PLN");
                if(info.isEmpty())info.add("§7Pusty kupon • zagra wybór ze stołu");
                put(49,Material.WRITABLE_BOOK,"§6Kupon • "+s.total()+" PLN",info.toArray(String[]::new));
            }
            put(46,Material.GOLD_NUGGET,"§650% salda","§7Ustaw stawkę");
            put(52,Material.GOLD_BLOCK,"§6ALL IN","§7Ustaw całe saldo");
            put(47,Material.OAK_DOOR,"§7Wróć do stołu");
            put(51,Material.EMERALD,"§a§lPOSTAW • "+s.total()+" PLN");
        }
    }
    private void chips(Player p,Table t,Selection s){Chips m=new Chips(t,s);m.draw();p.openInventory(m.inv);}
    @EventHandler public void chipsDrag(InventoryDragEvent e){if(e.getView().getTopInventory().getHolder() instanceof Chips)e.setCancelled(true);}
    @EventHandler public void chipsClick(InventoryClickEvent e){
        if(!(e.getView().getTopInventory().getHolder() instanceof Chips m))return;
        e.setCancelled(true);int n=e.getRawSlot();
        if(!(e.getWhoClicked() instanceof Player p)||n<0||n>=54||e.getClick()!=ClickType.LEFT)return;
        Table t=m.t;Selection s=m.s;
        try{
            if(tables.get(t.spec.id())!=t||selections.get(p.getUniqueId())!=s||!p.hasPermission(USE)||!enabled(t.spec.game())||
               t.status==null||!t.status.isValid()||p.getWorld()!=t.status.getWorld()||p.getLocation().distanceSquared(t.status.getLocation())>64)
                throw new IllegalArgumentException("Podejdź do aktywnego stołu i otwórz panel ponownie.");
            if(m.locked)return;
            if(n==47||n==51){
                if(n==51){if(p.isDead()||p.getGameMode()==GameMode.SPECTATOR)throw new IllegalArgumentException("Nie można teraz obstawiać.");bet(p,t,s);}
                m.locked=true;
                Bukkit.getScheduler().runTask(plugin,()->{if(p.getOpenInventory().getTopInventory().getHolder()==m)p.closeInventory();});return;
            }
            if(n==46||n==52)percentage(p,s,n==52);
            else if(n>=1&&n<=7)s.stake=n==4?10:CasinoMath.stake(s.stake,STEP[n-1]);
            else if(t.spec.game()==Game.ROULETTE){
                if(n==42&&!s.lines.isEmpty())s.lines.remove(s.lines.size()-1);
                else if(n==45)s.lines.clear();
                else if(n==40)s.add(s.choice,s.number);
                else if(n>=27&&n<=38)s.add(14,n-27);
                else if(n>=10&&n<=16||n>=19&&n<=25)s.add(n<=16?n-10:n-12,s.number);
                else return;
            }
            m.draw();state(p,t,s);
        }catch(RuntimeException ex){error(p,ex);}
    }
    private static class Selection{
        final List<Line> lines=new ArrayList<>();
        int total(){return lines.isEmpty()?stake:lines.stream().mapToInt(Line::amount).sum();}
        void add(int c,int n){
            if(lines.size()>=16||!lines.isEmpty()&&total()+stake>CasinoMath.MAX_TICKET)throw new IllegalArgumentException("Limit 16 pozycji i 59 652 323 PLN na kupon.");
            lines.add(new Line(c,n,stake));
        }
        UUID table;int stake=10,choice=0,number=0;
        Selection(UUID table){this.table=table;}
    }
    private record Bet(UUID player,String name,int stake,int choice,int number,List<Line> lines){}
    private static class Round{
        final LinkedHashMap<UUID,Bet> bets=new LinkedHashMap<>();
        int betTicks=120;
        int elapsed=0,result=0,crash=100,multiplier=100,safe=0,lastPocket=-1,lastSound=-10;
        int[] symbols=new int[3];
        final List<Integer> deck=new ArrayList<>(),hand=new ArrayList<>(),dealer=new ArrayList<>();
        final Set<Integer> mines=new HashSet<>(),revealed=new HashSet<>();
        Bet first(){return bets.values().iterator().next();}
    }
    private static class Table{
        final CasinoVisual.Spec spec;CasinoModel model;
        final Map<UUID,Entity> entities=new HashMap<>();
        final Map<Integer,TextDisplay> labels=new HashMap<>();
        final Map<Integer,BlockDisplay> tiles=new HashMap<>();
        final Map<Integer,BlockDisplay> dice=new HashMap<>();
        TextDisplay status;BlockDisplay ball;Round round;
        String display;int idle=0;
        Table(CasinoVisual.Spec spec){this.spec=spec;display=ready(spec.game());}
    }
    public CasinoModule(JavaPlugin plugin){
        this.plugin=plugin;visual=new CasinoVisual(plugin);wallet=new CasinoWallet();
        for(World w:Bukkit.getWorlds())for(Entity e:w.getEntities())register(e);
        refreshRanks();for(Table t:tables.values())restore(t);
        Bukkit.getPluginManager().registerEvents(this,plugin);
        ticker=Bukkit.getScheduler().runTaskTimer(plugin,this::tick,2,2);
    }
    private static String ready(Game game){String hint=switch(game){
            case ROULETTE->"STAWKA • kupon i rzędy";
            case BLACKJACK->"Zbliż się do 21 bez przekroczenia";
            case MINES->"Odkrywaj pola i odbierz wygraną";
            case CRASH->"Odbierz przed końcem lotu";
            case SLOTS->"Zakręć bębnami";
            case DICE->"Obstaw sumę oczek";
        };
        return "§6◆ §6§l"+game.title+" §6◆\n§f"+hint+"\n§7Ustaw stawkę  §8›  §a§lPOSTAW";}
    private static void msg(CommandSender p,String s){p.sendMessage("§6§lKasyno §8» §r"+s);}
    private static void bar(Player p,String s){p.sendActionBar(CasinoVisual.COLORS.deserialize(s));}
    private static String choice(Game game,Selection s){
        return switch(game){
            case ROULETTE->switch(s.choice){case 0->"§cCzerwone";case 1->"§fCzarne";case 2->"§aZero";default->"§6Numer "+s.number;};
            case DICE->switch(s.choice){case 0->"§62–6";case 1->"§68–12";default->"§e7";};
            default->"§6"+game.title;
        };
    }
    private NamespacedKey stakeKey(Selection s){return new NamespacedKey(plugin,"stake_"+s.table);}
    private void percentage(Player p,Selection s,boolean all){
        if(!s.lines.isEmpty())throw new IllegalArgumentException("Wyczyść kupon przed zmianą na procent salda.");
        s.stake=CasinoMath.fraction(wallet.balance(p.getName()),all);
    }
    private void state(Player p,Table t,Selection s){
        p.getPersistentDataContainer().set(stakeKey(s),PersistentDataType.INTEGER,s.stake);
        if(!CasinoEffects.quiet(p))p.playSound(p.getLocation(),Sound.UI_BUTTON_CLICK,.22f,1.35f);
        int balance=wallet.balance(p.getName());
        bar(p,"§6◆ §f"+t.spec.game().title+"  §8│  "+choice(t.spec.game(),s)+"  §8│  §7Stawka "+(balance<s.stake?"§c":"§6")+s.stake+" PLN"+(s.lines.isEmpty()?"":" §eKupon "+s.total())+"  §8│  §7Saldo §f"+balance+" PLN");
    }
    private Selection selected(Player p,Table t){
        Selection s=selections.get(p.getUniqueId());
        if(s==null||!s.table.equals(t.spec.id())){s=new Selection(t.spec.id());s.stake=CasinoMath.stake(p.getPersistentDataContainer().getOrDefault(stakeKey(s),PersistentDataType.INTEGER,10),0);selections.put(p.getUniqueId(),s);}return s;
    }
    private void fx(Table t,java.util.function.Consumer<CasinoModel> effect){
        if(t.model==null)return;
        try{effect.accept(t.model);}catch(RuntimeException ex){plugin.getLogger().log(Level.FINE,"Efekt kasyna",ex);}
    }
    private void register(Entity e){
        CasinoVisual.Data data=visual.data(e);if(data==null)return;
        if(data.role().equals(CasinoVisual.RANK)){
            if(e instanceof TextDisplay text){rankings.put(e.getUniqueId(),text);ranksDirty=true;}return;
        }
        CasinoVisual.Spec spec=visual.decode(e,data);if(spec==null)return;
        Table t=tables.computeIfAbsent(spec.id(),id->new Table(spec));
        if(!t.spec.equals(spec))return;
        t.entities.put(e.getUniqueId(),e);
        String r=data.role();
        if(e instanceof TextDisplay label&&Set.of("label20","label21","label22").contains(r)){
            CasinoVisual.text(label,CasinoVisual.label(spec.game(),Integer.parseInt(r.substring(5))));
            if(!r.equals("label21")&&label.addScoreboardTag("snnc_small23")){
                var tr=label.getTransformation();
                tr.getScale().mul(r.equals("label20")?.44f:.52f);
                label.setTransformation(tr);
            }
        }
        if(spec.studio()){
            if(t.model==null)t.model=new CasinoModel(visual,spec);
            t.model.bind(r,e);
        }else if(e instanceof TextDisplay text){
            text.setDefaultBackground(false);
            text.setBackgroundColor(org.bukkit.Color.fromARGB(185,18,16,14));
        }
        try{
            if(r.equals(CasinoVisual.STATUS)&&e instanceof TextDisplay d){t.status=d;CasinoVisual.text(d,t.display);}
            else if(r.equals(CasinoVisual.BALL)&&e instanceof BlockDisplay d)t.ball=d;
            else if(r.startsWith("label")&&e instanceof TextDisplay d)t.labels.put(Integer.parseInt(r.substring(5)),d);
            else if(r.startsWith("tile")&&e instanceof BlockDisplay d)t.tiles.put(Integer.parseInt(r.substring(4)),d);
            else if(r.startsWith("die")&&e instanceof BlockDisplay d)t.dice.put(Integer.parseInt(r.substring(3)),d);
        }catch(NumberFormatException ignored){}
        dirtyTables.add(spec.id());
    }
    @EventHandler public void load(EntitiesLoadEvent event){
        for(Entity e:event.getEntities())if(visual.data(e)!=null)register(e);
    }
    @EventHandler public void unload(EntitiesUnloadEvent event){
        for(Entity e:event.getEntities()){
            CasinoVisual.Data data=visual.data(e);if(data==null)continue;
            rankings.remove(e.getUniqueId());Table t=tables.get(data.id());if(t==null)continue;
            t.entities.remove(e.getUniqueId());if(t.model!=null)t.model.forget(e);t.labels.values().removeIf(x->x.getUniqueId().equals(e.getUniqueId()));
            t.tiles.values().removeIf(x->x.getUniqueId().equals(e.getUniqueId()));
            t.dice.values().removeIf(x->x.getUniqueId().equals(e.getUniqueId()));
            if(t.status!=null&&t.status.getUniqueId().equals(e.getUniqueId()))t.status=null;
            if(t.ball!=null&&t.ball.getUniqueId().equals(e.getUniqueId()))t.ball=null;
            if(t.round==null&&t.entities.isEmpty())tables.remove(data.id());
        }
    }
    private void status(Table t,String text){t.display=text;if(t.status!=null&&t.status.isValid())CasinoVisual.text(t.status,text);}
    private void label(Table t,int slot,String text){
        if(t.model!=null){
            if(slot==17&&t.spec.game()==Game.MINES)text="§a§lOK";
            if(slot==17&&t.spec.game()==Game.ROULETTE)text="§f§l0";
            if(slot==15&&t.spec.game()==Game.ROULETTE)text="§fCZERWONE";
            if(t.spec.game()==Game.DICE&&slot<10){
                String digit=text.replace("§f","");
                if(digit.length()==1&&digit.charAt(0)>='1'&&digit.charAt(0)<='6')
                    text="§0"+(char)(0x2680+digit.charAt(0)-'1');
                else text="§8"+digit;
            }
        }
        TextDisplay d=t.labels.get(slot);if(d!=null&&d.isValid())CasinoVisual.text(d,text);}
    private void tile(Table t,int slot,Material material){BlockDisplay d=t.tiles.get(slot);if(d!=null&&d.isValid()&&d.getBlock().getMaterial()!=material)d.setBlock(material.createBlockData());}
    private void restore(Table t){
        if(t.round!=null){
            if(t.spec.game()==Game.MINES)for(int slot:t.round.revealed){tile(t,slot,Material.GREEN_CONCRETE);label(t,slot,"§a✓");}
            return;
        }
        if(t.idle>0&&t.model!=null)return;
        if(t.idle<=0)status(t,ready(t.spec.game()));
        fx(t,CasinoModel::reset);
        if(t.model==null)for(BlockDisplay die:t.dice.values())visual.die(die,0,0,true);
        for(int i=0;i<25;i++){
            String text=CasinoVisual.label(t.spec.game(),i);
            if(!text.isEmpty())label(t,i,text);
            tile(t,i,CasinoVisual.material(t.spec.game(),i));
        }
    }
    private void refreshRanks(){
        ranksDirty=false;Map<String,List<CasinoWallet.Entry>> cache=new HashMap<>();
        rankings.values().removeIf(d->!d.isValid());
        for(TextDisplay d:rankings.values()){
            CasinoVisual.Data data=visual.data(d);if(data==null)continue;
            Game game=data.info().equals("all")?null:Game.parse(data.info());
            List<CasinoWallet.Entry> list=cache.computeIfAbsent(data.info(),k->wallet.top(game));
            StringBuilder sb=new StringBuilder("§6§l"+(game==null?"KASYNO":game.title.toUpperCase(Locale.ROOT))+"\n§7Największy zysk netto\n");
            if(list.isEmpty())sb.append("§7Brak dodatniego wyniku");
            for(int i=0;i<list.size();i++){var e=list.get(i);if(i>0)sb.append("\n");sb.append("§6").append(i+1).append(". §f").append(e.name()).append(" §8| §a").append(e.profit()).append(" PLN");}
            CasinoVisual.text(d,sb.toString());
        }
    }
    private void error(Player p,RuntimeException ex){
        if(ex instanceof IllegalArgumentException)msg(p,"§c"+ex.getMessage());
        else {plugin.getLogger().log(Level.SEVERE,"Błąd kasyna",ex);msg(p,"§cOperacja nieudana. Sprawdź log serwera.");}
    }
    private void panel(PlayerInteractEntityEvent e){
        if(!(e.getRightClicked() instanceof Interaction hit))return;
        CasinoVisual.Data data=visual.data(hit);if(data==null||!data.role().startsWith("button"))return;
        e.setCancelled(true);if(e.getHand()!=EquipmentSlot.HAND)return;
        Player p=e.getPlayer();
        if(!p.hasPermission(USE)||hit.getLocation().distanceSquared(p.getLocation())>36)return;
        long now=System.nanoTime();Long last=clicks.get(p.getUniqueId());
        if(last!=null&&now-last<250_000_000L)return;clicks.put(p.getUniqueId(),now);
        Table t=tables.get(data.id());if(t==null||!t.entities.containsKey(hit.getUniqueId()))return;
        try{
            if(t.model!=null){
                if(!enabled(t.spec.game()))throw new IllegalArgumentException("Ta gra jest wyłączona.");
                int id=t.model.aim(p);
                if(id<0)return;
                if(id>=101&&id<=136&&t.spec.game()==Game.ROULETTE){
                    Selection select=selected(p,t);select.choice=3;select.number=id-100;state(p,t,select);
                }else if(id==30||id==31){
                    Selection select=selected(p,t);select.stake=CasinoMath.stake(select.stake,id==30?500:1000);state(p,t,select);
                }else action(p,t,id==32?24:id);
                fx(t,m->m.press(p,id));
                return;
            }
            int slot=data.role().equals("buttonGrid")?t.spec.aimed(p):data.role().equals("button24lever")?24:Integer.parseInt(data.role().substring(6));
            if(slot<0||slot>=25||t.spec.layout().index(slot)<0||!CasinoVisual.button(t.spec.game(),slot))return;
            action(p,t,slot);
            Location center=t.spec.cell(t.spec.layout().index(slot));
            if(!CasinoEffects.quiet(p))p.spawnParticle(Particle.REDSTONE,t.spec.outward(center,.16),5,.12,.045,.12,0,
                new Particle.DustOptions(Color.fromRGB(255,157,42),.8f));
        }catch(RuntimeException ex){error(p,ex);}
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interact(PlayerInteractEntityEvent e){panel(e);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true) public void interactAt(PlayerInteractAtEntityEvent e){panel(e);}
    @EventHandler public void quit(PlayerQuitEvent e){recentResults.remove(e.getPlayer().getUniqueId());selections.remove(e.getPlayer().getUniqueId());clicks.remove(e.getPlayer().getUniqueId());}
    private void action(Player p,Table t,int slot){
        if(!enabled(t.spec.game()))throw new IllegalArgumentException("Ta gra jest wyłączona.");
        Game game=t.spec.game();Selection s=selected(p,t);
        if(slot>=20){
            switch(slot){case 20->{chips(p,t,s);return;}case 21,22->percentage(p,s,slot==22);case 23->{s.stake=10;s.lines.clear();}case 24->{bet(p,t,s);return;}default->{}}
            state(p,t,s);return;
        }
        if(game==Game.ROULETTE){
            if(slot<=17)s.choice=slot-15;
            else{s.choice=3;s.number=Math.floorMod(s.number+(slot==18?-1:1),37);}
            state(p,t,s);return;
        }
        if(game==Game.DICE){s.choice=slot-15;state(p,t,s);return;}
        Round r=t.round;if(r==null||!r.bets.containsKey(p.getUniqueId()))throw new IllegalArgumentException("Najpierw postaw własny zakład.");
        if(game==Game.BLACKJACK){
            if(slot==15){
                r.hand.add(draw(r));sound(t,Sound.ITEM_BOOK_PAGE_TURN,.24f,1.1f);
                if(CasinoMath.hand(r.hand)>=21)finishBlackjack(t);else{r.elapsed=0;showBlackjack(t,false);}
            }else if(slot==16)finishBlackjack(t);
        }else if(game==Game.MINES){
            if(slot==17){if(r.safe==0)throw new IllegalArgumentException("Odkryj najpierw jedno pole.");finish(t,r,CasinoMath.minePayout(r.first().stake,r.safe),"Odebrano po "+r.safe+" polach");}
            else if(slot<15){
                if(r.revealed.contains(slot))throw new IllegalArgumentException("Pole już odkryte.");
                if(r.mines.contains(slot)){fx(t,m->m.reveal(slot,true,r.safe));sound(t,Sound.BLOCK_STONE_BREAK,.3f,.8f);for(int mine:r.mines){tile(t,mine,Material.RED_CONCRETE);label(t,mine,"§c✕");}finish(t,r,0,"Mina!");}
                else{
                    r.revealed.add(slot);r.safe++;r.elapsed=0;fx(t,m->m.reveal(slot,false,r.safe));sound(t,Sound.BLOCK_NOTE_BLOCK_PLING,.22f,1.1f);tile(t,slot,Material.GREEN_CONCRETE);label(t,slot,"§a✓");
                    if(r.safe==7)finish(t,r,CasinoMath.minePayout(r.first().stake,r.safe),"Wszystkie bezpieczne pola!");
                    else status(t,"§6§lMines\n§f"+r.first().name+" §8| §a"+r.safe+"/7\n§7Odbierz: §a"+CasinoMath.minePayout(r.first().stake,r.safe)+" PLN");
                }
            }
        }else if(game==Game.CRASH&&slot==17){
            if(r.multiplier>=r.crash)throw new IllegalArgumentException("Runda zakończona.");
            finish(t,r,CasinoMath.crashPayout(r.first().stake,r.multiplier),"Odebrano ×"+multiple(r.multiplier));
        }
    }
    private void bet(Player p,Table t,Selection s){
        if((p.getScoreboardTags().contains("snnc_job_active")||p.getScoreboardTags().contains("snnc_rp_active")))throw new IllegalArgumentException("Najpierw zakończ pracę.");
        Game g=t.spec.game();Round current=t.round;
        if(current==null){
            Long until=roundCooldown.get(t.spec.id());
            long left=until==null?0:Math.max(0,until-System.nanoTime());
            int wait=CasinoEffectsMath.cooldownSeconds(t.idle,left);
            if(wait>0)throw new IllegalArgumentException("Następna runda za "+wait+" s.");
        }
        if(current!=null&&(g!=Game.ROULETTE||current.elapsed>=current.betTicks))throw new IllegalArgumentException("Runda trwa. Poczekaj na jej zakończenie.");
        if(current!=null&&current.bets.size()>=32)throw new IllegalArgumentException("Limit 32 zakładów w rundzie.");
        if(t.status==null||!t.status.isValid())throw new IllegalArgumentException("Stanowisko nie jest w pełni wczytane.");
        // Precompute the result before reserving any money. A bet is irrevocably locked until settlement.
        Round fresh=current==null?new Round():current;
        if(current==null){
            switch(g){
                case ROULETTE->{fresh.result=rng.nextInt(37);fresh.betTicks=20*Math.max(1,Math.min(120,plugin.getConfig().getInt("casino.roulette-betting-seconds",6)));}
                case SLOTS->{for(int i=0;i<3;i++)fresh.symbols[i]=rng.nextInt(SYMBOLS.length);}
                case DICE->{fresh.symbols[0]=1+rng.nextInt(6);fresh.symbols[1]=1+rng.nextInt(6);}
                case BLACKJACK->{for(int i=0;i<52;i++)fresh.deck.add(i);Collections.shuffle(fresh.deck,rng);fresh.hand.add(draw(fresh));fresh.dealer.add(draw(fresh));fresh.hand.add(draw(fresh));fresh.dealer.add(draw(fresh));}
                case MINES->{List<Integer> cells=new ArrayList<>(List.of(1,2,3,6,7,8,11,12,13));Collections.shuffle(cells,rng);fresh.mines.addAll(cells.subList(0,2));}
                case CRASH->fresh.crash=CasinoMath.crashTarget(rng.nextDouble());
            }
        }
        int total=s.total();
        List<Line> ticket=s.lines.isEmpty()?List.of(new Line(s.choice,s.number,s.stake)):List.copyOf(s.lines);
        wallet.reserve(p.getName(),total);
        if(current==null)fx(t,CasinoModel::reset);
        Bet placed=new Bet(p.getUniqueId(),p.getName(),total,s.choice,s.number,ticket);s.lines.clear();
        fresh.bets.put(p.getUniqueId(),placed);
        t.round=fresh;
        sound(t,Sound.BLOCK_CHAIN_PLACE,.28f,1.56f);
        if(g==Game.BLACKJACK)sound(t,Sound.ITEM_BOOK_PAGE_TURN,.42f,1.14f);
        if(g==Game.SLOTS)sound(t,Sound.BLOCK_PISTON_EXTEND,.22f,1.46f);
        if(current==null){t.idle=0;for(int i=0;i<25;i++){tile(t,i,CasinoVisual.material(g,i));String text=CasinoVisual.label(g,i);if(!text.isEmpty())label(t,i,text);}}
        msg(p,"§aZakład przyjęty: §f"+total+" PLN §8| "+(g==Game.ROULETTE?ticket.stream().map(Line::title).toList().toString():choice(g,s)));if(!CasinoEffects.quiet(p))p.playSound(p.getLocation(),Sound.BLOCK_NOTE_BLOCK_PLING,.45f,1.3f);
        if(g==Game.ROULETTE)status(t,"§6§lRuletka\n§7Zakłady: §f"+fresh.bets.size()+" §8| §6"+Math.max(1,(fresh.betTicks-fresh.elapsed+19)/20)+" s");
        else if(g==Game.BLACKJACK){showBlackjack(t,false);if(CasinoMath.hand(fresh.hand)==21||CasinoMath.hand(fresh.dealer)==21)finishBlackjack(t);}
        else if(g==Game.MINES)status(t,"§6§lMines\n§f"+placed.name+"\n§7Odkryj bezpieczne pole. 2 miny.");
        else status(t,"§6§l"+g.title+"\n§f"+placed.name+" §8| §6"+placed.stake+" PLN");
    }
    private static int draw(Round r){return r.deck.remove(r.deck.size()-1);}
    private static String card(int card){return new String[]{"A","2","3","4","5","6","7","8","9","10","J","Q","K"}[card%13]+new String[]{"♠","♥","♦","♣"}[card/13];}
    private static String cards(List<Integer> cards){return cards.stream().map(CasinoModule::card).reduce((a,b)->a+"  "+b).orElse("");}
    private static String ink(Table t,int card){
        return (t.model==null?"§f":card/13==1||card/13==2?"§4§l":"§0§l")+card(card);
    }
    private void showBlackjack(Table t,boolean reveal){
        Round r=t.round;
        for(int i=0;i<5;i++){
            boolean dealer=i<r.dealer.size();
            label(t,i,dealer?(i==0||reveal?ink(t,r.dealer.get(i)):"§6◆"):"§7·");
            tile(t,i,dealer?(t.model!=null&&i!=0&&!reveal?Material.RED_TERRACOTTA:Material.WHITE_CONCRETE):Material.GREEN_TERRACOTTA);
            int index=i;
            if(dealer)fx(t,m->m.deal(index));
            boolean hand=i<r.hand.size();
            label(t,5+i,hand?ink(t,r.hand.get(i)):"§6·");
            if(hand)fx(t,m->m.deal(index+5));
            tile(t,5+i,hand?Material.QUARTZ_BLOCK:Material.GREEN_TERRACOTTA);
        }
        status(t,"§6§lBlackjack §8| §f"+r.first().name+"\n§7Krupier: §f"+(reveal?cards(r.dealer)+" ("+CasinoMath.hand(r.dealer)+")":card(r.dealer.get(0))+"  ?")+"\n§7Gracz: §f"+cards(r.hand)+" §6("+CasinoMath.hand(r.hand)+")");
    }
    private void finishBlackjack(Table t){
        Round r=t.round;
        if(CasinoMath.hand(r.hand)<=21)while(CasinoMath.hand(r.dealer)<17)r.dealer.add(draw(r));
        int p=CasinoMath.hand(r.hand),d=CasinoMath.hand(r.dealer);
        int payout=CasinoMath.blackjack(r.first().stake,r.hand,r.dealer);
        showBlackjack(t,true);
        String result="Gracz "+p+" | Krupier "+d+"\n§7"+cards(r.hand)+" / "+cards(r.dealer);
        finish(t,r,payout,result);
    }
    private static String multiple(int cents){return String.format(Locale.ROOT,"%.2f",cents/100.0);}
    private void notify(Bet bet,Game g,int payout){
        Player p=Bukkit.getPlayer(bet.player);
        if(p!=null){
            int net=payout-bet.stake;String result=net>0?"§a+"+net+" PLN":net==0?"§7Zwrot zakładu":"§c"+net+" PLN";
            msg(p,"§7"+g.title+" §8| "+result+" §8| §7Saldo: §f"+wallet.balance(bet.name)+" PLN");
            recentResults.put(p.getUniqueId(),new RecentResult(result,System.nanoTime()+2_000_000_000L));
            bar(p,result+" §8| §7Saldo: §a"+wallet.balance(bet.name)+" PLN");
            try{CasinoEffects.result(p,net);}catch(RuntimeException cosmetic){plugin.getLogger().log(Level.FINE,"Nie odtworzono efektu wyniku",cosmetic);}
        }
        if(payout-bet.stake>=100)Bukkit.broadcastMessage("§6§lKasyno §8» §f"+bet.name+" §7wygrał §a"+(payout-bet.stake)+" PLN §7— "+g.title);
    }
    private void finish(Table t,Round r,int payout,String result){
        Bet b=r.first();wallet.settle(b.name,b.stake,payout,t.spec.game());
        // Remove the reservation from memory before sending cosmetic notifications.
        r.bets.remove(b.player);t.round=null;cooldown(t);ranksDirty=true;
        status(t,"§6§l"+t.spec.game().title+"\n§f"+result+"\n"+(payout>b.stake?"§aWygrana "+payout+" PLN":payout==b.stake?"§7Zwrot "+payout+" PLN":"§cPrzegrana"));
        fx(t,m->m.result(payout>b.stake));
        notify(b,t.spec.game(),payout);
    }
    private void sound(Table t,Sound sound,float volume,float pitch){
        try{CasinoEffects.click(t.spec,sound,volume,pitch);}catch(RuntimeException cosmetic){plugin.getLogger().log(Level.FINE,"Nie odtworzono dźwięku maszyny",cosmetic);}
    }
    private void roulette(Table t,Round r){
        if(r.elapsed<r.betTicks){
            if(r.elapsed%20==0)status(t,"§6§lRuletka\n§7Zakłady: §f"+r.bets.size()+" §8| §6"+(r.betTicks-r.elapsed+19)/20+" s");
            return;
        }
        int animation=r.elapsed-r.betTicks;
        if(animation<CasinoEffectsMath.WHEEL_TICKS){
            double position=CasinoEffectsMath.wheelPosition(r.result,animation);
            if(t.model!=null)fx(t,m->m.spin(position,animation));else visual.ball(t.ball,t.spec,position);
            int pocket=(int)Math.floor(position);
            if(pocket!=r.lastPocket&&animation-r.lastSound>=4){
                r.lastPocket=pocket;r.lastSound=animation;
                sound(t,Sound.BLOCK_STONE_BUTTON_CLICK_ON,.25f,(float)(1.45-.55*animation/CasinoEffectsMath.WHEEL_TICKS));
            }
            if(animation==0)status(t,"§6§lRuletka\n§7Zakłady zamknięte • Losowanie");
            return;
        }
        if(t.model!=null)fx(t,m->m.spin(r.result,100));else visual.ball(t.ball,t.spec,r.result);
        sound(t,Sound.BLOCK_NOTE_BLOCK_BELL,.35f,1.22f);
        sound(t,Sound.BLOCK_STONE_BUTTON_CLICK_OFF,.33f,.9f);int n=CasinoMath.WHEEL[r.result];
        for(Bet b:new ArrayList<>(r.bets.values())){
            int payout=b.lines.stream().mapToInt(x->CasinoMath.roulette(x.amount,x.choice,x.number,n)).sum();
            wallet.settle(b.name,b.stake,payout,Game.ROULETTE);r.bets.remove(b.player);notify(b,Game.ROULETTE,payout);
        }
        t.round=null;cooldown(t);ranksDirty=true;status(t,"§6§lRuletka\n"+(n==0?"§a":CasinoMath.red(n)?"§c":"§f")+"§l"+n+" "+CasinoMath.color(n));
    }
    private boolean enabled(Game g){return plugin.getConfig().getBoolean("modules.casino",true)&&plugin.getConfig().getBoolean("casino.games."+g.name().toLowerCase(Locale.ROOT)+".enabled",true);}
    public void settingsChanged(){for(Table t:new ArrayList<>(tables.values()))if(!enabled(t.spec.game())){refund(t);roundCooldown.remove(t.spec.id());t.idle=0;restore(t);}}
    private void cooldown(Table t){int seconds=Math.max(0,Math.min(300,plugin.getConfig().getInt("casino.games."+t.spec.game().name().toLowerCase(Locale.ROOT)+".cooldown",5)));t.idle=Math.max(2,seconds*20);roundCooldown.put(t.spec.id(),System.nanoTime()+seconds*1_000_000_000L);}
    private void tickTable(Table t){
        Round r=t.round;
        if(t.spec.game()==Game.BLACKJACK)fx(t,CasinoModel::settleCards);
        if(r==null){
            if(t.idle>0){
                t.idle-=2;
                if(t.idle<=0)restore(t);
                else if(t.idle%20==0&&t.status!=null&&t.status.isValid())CasinoVisual.text(t.status,t.display+"\n§7Następna runda za §6"+((t.idle+19)/20)+" s");
            }return;
        }
        r.elapsed+=2;
        Game g=t.spec.game();
        switch(g){
            case ROULETTE->roulette(t,r);
            case SLOTS->{
                fx(t,m->m.reels(r.elapsed));
                if(r.elapsed<60){
                    for(int j=0;j<3;j++){
                        int stop=36+j*10;
                        if(r.elapsed==stop){
                            label(t,6+j,SYMBOLS[r.symbols[j]]);
                            sound(t,Sound.BLOCK_STONE_BUTTON_CLICK_ON,.33f,.85f+j*.22f);
                        }else if(r.elapsed<stop&&r.elapsed%4==0)
                            label(t,6+j,SYMBOLS[rng.nextInt(SYMBOLS.length)]);
                    }
                    if(r.elapsed<56&&r.elapsed%4==0)sound(t,Sound.BLOCK_NOTE_BLOCK_HAT,.14f,1.2f);
                }
                else{for(int j=0;j<3;j++)label(t,6+j,SYMBOLS[r.symbols[j]]);finish(t,r,CasinoMath.slots(r.first().stake,r.symbols[0],r.symbols[1],r.symbols[2]),SYMBOLS[r.symbols[0]]+" "+SYMBOLS[r.symbols[1]]+" "+SYMBOLS[r.symbols[2]]);}
            }
            case DICE->{
                if(t.model!=null)fx(t,m->m.roll(r.elapsed));
                if(r.elapsed<50){
                    if(r.elapsed%6==0){
                        label(t,6,"§f"+(1+rng.nextInt(6)));label(t,8,"§f"+(1+rng.nextInt(6)));
                        if(t.model==null){visual.die(t.dice.get(6),r.elapsed,0,false);visual.die(t.dice.get(8),r.elapsed,2,false);}
                        sound(t,Sound.BLOCK_BONE_BLOCK_HIT,.31f,.85f+r.elapsed*.012f);
                    }
                }else{
                    if(t.model==null){visual.die(t.dice.get(6),0,0,true);visual.die(t.dice.get(8),0,0,true);}
                    sound(t,Sound.BLOCK_STONE_HIT,.35f,.85f);
                    label(t,6,"§f"+r.symbols[0]);label(t,8,"§f"+r.symbols[1]);
                    int sum=r.symbols[0]+r.symbols[1];
                    finish(t,r,CasinoMath.dice(r.first().stake,r.first().choice,sum),r.symbols[0]+" + "+r.symbols[1]+" = "+sum);
                }
            }
            case BLACKJACK->{if(r.elapsed>=600)finishBlackjack(t);}
            case MINES->{if(r.elapsed>=600){int payout=CasinoMath.minePayout(r.first().stake,r.safe);finish(t,r,payout,"Koniec czasu");}}
            case CRASH->{
                int next=100+r.elapsed/2*4;
                if(next>=r.crash||r.elapsed%4==0)fx(t,m->m.flight(Math.min(next,r.crash),next>=r.crash));
                if(next<r.crash&&r.elapsed%20==0)sound(t,Sound.BLOCK_NOTE_BLOCK_BIT,.17f,Math.min(1.95f,.8f+next/600f));
                if(next>=r.crash){sound(t,Sound.BLOCK_NOTE_BLOCK_BASS,.3f,.8f);r.multiplier=r.crash;label(t,7,"§c×"+multiple(r.crash));tile(t,7,Material.RED_CONCRETE);finish(t,r,0,"Crash ×"+multiple(r.crash));}
                else{
                    r.multiplier=next;
                    if(r.elapsed%4==0){label(t,7,"§a×"+multiple(next));status(t,"§6§lCrash\n§a§l×"+multiple(next)+"\n§7Odbierz §f"+CasinoMath.crashPayout(r.first().stake,next)+" PLN");}
                }
            }
        }
    }
    private record RecentResult(String text,long until){}
    private final Map<UUID,RecentResult> recentResults=new HashMap<>();
    private int previewClock;

    private void preview(Player p,long now){
        if(p.isDead()||!p.hasPermission(USE))return;
        Location eye=p.getEyeLocation();
        boolean nearby=false;
        for(Table t:tables.values()){
            if(t.spec.world()==eye.getWorld()&&eye.distanceSquared(t.spec.base())<=100){nearby=true;break;}
        }
        if(!nearby)return;
        var hit=eye.getWorld().rayTrace(eye,eye.getDirection(),5.5,FluidCollisionMode.NEVER,true,0,
            e->e instanceof Interaction&&visual.data(e)!=null);
        if(hit==null||hit.getHitEntity()==null)return;
        var data=visual.data(hit.getHitEntity());
        if(data==null||!data.role().startsWith("button"))return;
        Table t=tables.get(data.id());
        if(t==null||!enabled(t.spec.game()))return;
        UUID id=p.getUniqueId();
        // Looking at a different machine must never replace a pending roulette ticket.
        Selection current=selections.get(id);
        boolean same=current!=null&&current.table.equals(t.spec.id());
        int stake=same?current.stake:CasinoMath.stake(p.getPersistentDataContainer()
            .getOrDefault(stakeKey(new Selection(t.spec.id())),PersistentDataType.INTEGER,10),0);
        Bet placed=t.round==null?null:t.round.bets.get(id);
        String extra=same&&!current.lines.isEmpty()?"  §8│  §7Kupon §e"+current.total()+" PLN":"";
        if(placed!=null)extra+="  §8│  §7Postawiono §a"+placed.stake+" PLN";
        RecentResult result=recentResults.get(id);
        if(result!=null&&now<result.until())extra+="  §8│  "+result.text();
        bar(p,"§6◆ §f"+t.spec.game().title+"  §8│  §7Stawka §6§l"+stake+" PLN"+extra);
    }
    private void tick(){
        long now=System.nanoTime();roundCooldown.values().removeIf(until->until<=now);
        for(UUID id:new ArrayList<>(dirtyTables)){
            Table t=tables.get(id);dirtyTables.remove(id);
            if(t!=null)try{restore(t);}catch(RuntimeException e){plugin.getLogger().log(Level.WARNING,"Błąd odświeżenia stołu",e);}
        }
        for(Table t:new ArrayList<>(tables.values())){
            try{if(!enabled(t.spec.game())){if(t.round!=null)refund(t);else if(t.idle!=0){t.idle=0;restore(t);}}else if(t.round!=null||t.idle>0) tickTable(t);}
            catch(RuntimeException e){
                plugin.getLogger().log(Level.SEVERE,"Błąd rundy "+t.spec.id(),e);
                refund(t);
            }
            if(t.round==null&&t.entities.isEmpty())tables.remove(t.spec.id());
        }
        if(++previewClock>=3){
            previewClock=0;
            recentResults.values().removeIf(v->now>=v.until());
            if(!tables.isEmpty())for(Player viewer:Bukkit.getOnlinePlayers()){
                try{preview(viewer,now);}
                catch(RuntimeException ex){plugin.getLogger().log(Level.FINE,"Podgląd stawki",ex);}
            }
        }
        if(ranksDirty)try{refreshRanks();}catch(RuntimeException e){ranksDirty=false;plugin.getLogger().log(Level.WARNING,"Błąd rankingu",e);}
    }
    private void refund(Table t){
        Round r=t.round;if(r==null)return;
        for(Bet b:new ArrayList<>(r.bets.values())){
            try{if(wallet.pending(b.name)==b.stake){wallet.settle(b.name,b.stake,b.stake,null);Player p=Bukkit.getPlayer(b.player);if(p!=null)msg(p,"§eRunda przerwana. Zwrócono "+b.stake+" PLN.");}}
            catch(RuntimeException e){plugin.getLogger().log(Level.SEVERE,"Nie zwrócono rezerwacji "+b.name+"; pozostaje do odzyskania.",e);}
        }
        t.round=null;t.idle=0;try{restore(t);}catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd odświeżenia stołu",ex);}
    }
    private void upgrade(Player p){
        var ray=p.getWorld().rayTraceEntities(p.getEyeLocation(),p.getEyeLocation().getDirection(),5.5,
            e->e instanceof Interaction&&visual.data(e)!=null);
        if(ray==null||ray.getHitEntity()==null)throw new IllegalArgumentException("Wyceluj w przycisk maszyny.");
        var data=visual.data(ray.getHitEntity());Table old=tables.get(data.id());
        if(old==null||!old.spec.compact())throw new IllegalArgumentException("Obsługiwane są kompaktowe maszyny 1.19.0.");
        if(old.spec.studio())throw new IllegalArgumentException("Maszyna ma już nowy model.");
        if(old.round!=null||old.idle>0)throw new IllegalArgumentException("Poczekaj na koniec rundy i odliczania.");
        var s=old.spec;
        Location center=s.base();
        if(s.game()==Game.DICE)center.add(.24*s.dx(),0,.24*s.dz());
        for(int x=-3;x<=3;x++)for(int z=-3;z<=3;z++)
            if(!s.world().isChunkLoaded((center.getBlockX()+x)>>4,(center.getBlockZ()+z)>>4))
                throw new IllegalArgumentException("Wczytaj wszystkie chunki przy maszynie.");
        var next=new CasinoVisual.Spec(UUID.randomUUID(),s.game(),s.world(),center.getX(),center.getY(),center.getZ(),
                s.dx(),s.dz(),s.layout(),s.wall(),s.model(),true,true);
        for(int i=0;i<next.layout().size();i++){
            var support=next.support(i);
            if(!support.getType().isSolid()||!support.getRelative(next.cabinet()?org.bukkit.block.BlockFace.UP:next.face()).isPassable())
                throw new IllegalArgumentException("Brak wolnej powierzchni pod nowy model.");
        }
        List<Entity> created=visual.create(next);
        try{
            created.forEach(this::register);
            Table now=tables.get(next.id());
            if(now==null||now.status==null||now.entities.size()!=created.size())throw new IllegalStateException("Niepełny model");
        }catch(RuntimeException ex){
            created.forEach(Entity::remove);tables.remove(next.id());dirtyTables.remove(next.id());throw ex;
        }
        for(Entity e:new ArrayList<>(old.entities.values()))e.remove();
        tables.remove(s.id());dirtyTables.remove(s.id());roundCooldown.remove(s.id());
        msg(p,"§aWymieniono model §f"+s.game().title+" §7• "+next.id().toString().substring(0,8));
    }
    public boolean command(CommandSender sender,String command,String[] args){
        try{
            if(command.equals("casino")){
                if(!(sender instanceof Player p)||!p.hasPermission(USE))throw new IllegalArgumentException("Brak dostępu.");
                if(args.length==1&&args[0].equalsIgnoreCase("claim"))msg(p,"§aOdebrano zaległe środki: "+wallet.claim(p.getName())+" PLN.");
                else if(args.length==1&&args[0].equalsIgnoreCase("efekty")){
                    boolean muted=p.getScoreboardTags().contains(CasinoEffects.QUIET);
                    if(muted)p.removeScoreboardTag(CasinoEffects.QUIET);else p.addScoreboardTag(CasinoEffects.QUIET);
                    msg(p,muted?"§aEfekty maszyn włączone.":"§7Wyciszono dźwięki i cząsteczki maszyn.");
                }else if(args.length==1&&args[0].equalsIgnoreCase("zasady")){
                    msg(p,"§6Ruletka §7• Kolor ×2, numer lub zero ×36. Potwierdź przez POSTAW.");
                    msg(p,"§6Blackjack §7• Nie przekraczaj 21. Wygrana ×2, naturalne 21 ×2,5, remis to zwrot.");
                    msg(p,"§6Kości §7• Suma 2–6 lub 8–12 daje ×2. Siedem daje ×5.");
                    msg(p,"§6Automat §7• Para to zwrot, trójka ×8, trzy gwiazdy ×20. Dźwignia pobiera stawkę.");
                    msg(p,"§6Mines §7• Dwie miny. Kliknij OK po odkryciu bezpiecznego pola, aby odebrać wypłatę.");
                    msg(p,"§6Crash §7• Odbierz przed awarią. Mnożniki obejmują stawkę.");
                }else msg(p,"§7/casino zasady  •  /casino efekty  •  /casino claim");
                return true;
            }
            if(!sender.hasPermission(ADMIN))throw new IllegalArgumentException("Nie masz uprawnień.");
            if(!(sender instanceof Player p))throw new IllegalArgumentException("Ta komenda wymaga gracza.");
            if(args.length==1&&args[0].equalsIgnoreCase("upgrade")){upgrade(p);return true;}
            if((args.length==2||args.length==3)&&args[0].equalsIgnoreCase("create")){
                CasinoVisual.Spec spec=visual.spec(p,Game.parse(args[1]),args.length==3?args[2].toLowerCase(Locale.ROOT):"auto");
                List<Entity> spawned=visual.create(spec);spawned.forEach(this::register);
                msg(p,"§aPostawiono "+spec.game().title+" "+spec.description()+". §7ID: "+spec.id().toString().substring(0,8));
            }else if(args.length==2&&args[0].equalsIgnoreCase("ranking")){
                Game game=args[1].equalsIgnoreCase("all")?null:Game.parse(args[1]);
                TextDisplay rank=visual.createRank(p,game);register(rank);refreshRanks();msg(p,"§aPostawiono ranking.");
            }else if(args.length==1&&args[0].equalsIgnoreCase("remove")){
                Entity closest=p.getNearbyEntities(6,6,6).stream().filter(e->visual.data(e)!=null)
                    .min(Comparator.comparingDouble(e->e.getLocation().distanceSquared(p.getLocation()))).orElse(null);
                if(closest==null)throw new IllegalArgumentException("Brak maszyny lub rankingu w pobliżu.");
                CasinoVisual.Data data=visual.data(closest);Table t=tables.get(data.id());
                if(t!=null&&t.round!=null)throw new IllegalArgumentException("Poczekaj na zakończenie rundy.");
                if(t!=null)for(int i=0;i<t.spec.layout().size();i++){Location l=t.spec.cell(i);var support=t.spec.support(i);if(!t.spec.world().isChunkLoaded(support.getX()>>4,support.getZ()>>4)||!t.spec.world().isChunkLoaded(l.getBlockX()>>4,l.getBlockZ()>>4))throw new IllegalArgumentException("Wczytaj cały obszar maszyny przed usunięciem.");}
                int n=0;for(Entity e:p.getWorld().getEntities()){CasinoVisual.Data d=visual.data(e);if(d!=null&&d.id().equals(data.id())){rankings.remove(e.getUniqueId());e.remove();n++;}}
                tables.remove(data.id());msg(p,"§aUsunięto "+n+" elementów.");
            }else msg(p,"§7/casinoadmin create <roulette|slots|dice|blackjack|mines|crash> [floor|wall]\n§7/casinoadmin ranking <all|gra>\n§7/casinoadmin upgrade | remove");
        }catch(IllegalArgumentException ex){msg(sender,"§c"+ex.getMessage());}
        catch(RuntimeException ex){plugin.getLogger().log(Level.WARNING,"Błąd komendy kasyna",ex);msg(sender,"§cOperacja nieudana.");}
        return true;
    }
    public List<String> complete(CommandSender s,String name,String[] a){
        List<String> opts=List.of();if(a.length==0)return opts;
        if(name.equals("casino")&&a.length==1)opts=List.of("claim","zasady","efekty");
        else if(name.equals("casinoadmin")&&s.hasPermission(ADMIN)){
            if(a.length==1)opts=List.of("create","ranking","remove","upgrade");
            else if(a.length==2&&Set.of("create","ranking").contains(a[0])){
                List<String> all=new ArrayList<>();if(a[0].equals("ranking"))all.add("all");
                for(Game g:Game.values())all.add(g.name().toLowerCase(Locale.ROOT));opts=all;
            }else if(a.length==3&&a[0].equalsIgnoreCase("create")){
                try{opts=CasinoLayout.supportsWall(Game.parse(a[1]))?List.of("floor","wall"):List.of("floor");}catch(IllegalArgumentException ignored){}
            }
        }
        String prefix=a[a.length-1].toLowerCase(Locale.ROOT);return opts.stream().filter(x->x.startsWith(prefix)).toList();
    }
    public void disable(){ticker.cancel();for(Table t:new ArrayList<>(tables.values()))refund(t);}
}
