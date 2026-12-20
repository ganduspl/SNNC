package pl.gandus.snnc.casino;
import org.bukkit.*;
import org.bukkit.entity.Player;

/** Bounded feedback, separate from outcomes and payouts. */
final class CasinoEffects {
    static final String QUIET="snnc_casino_quiet";
    static boolean quiet(Player p){return p.getScoreboardTags().contains(QUIET);}
    static void click(CasinoVisual.Spec s,Sound sound,float volume,float pitch){
        Location origin=s.base();
        for(Player player:s.world().getPlayers()){
            double d=player.getLocation().distanceSquared(origin);
            if(d<100&&!quiet(player))player.playSound(origin,sound,SoundCategory.BLOCKS,(float)(volume*(1-d/100)),pitch);
        }
    }
    static void result(Player p,int net){
        if(quiet(p))return;
        int tier=CasinoEffectsMath.tier(net);
        Location at=p.getLocation();
        if(tier==0){
            p.playSound(at,net==0?Sound.BLOCK_NOTE_BLOCK_PLING:Sound.BLOCK_NOTE_BLOCK_BASS,SoundCategory.BLOCKS,.26f,net==0?1f:.8f);
            return;
        }
        Sound sound=switch(tier){
            case 1->Sound.ENTITY_EXPERIENCE_ORB_PICKUP;
            case 2->Sound.BLOCK_NOTE_BLOCK_CHIME;
            case 3->Sound.ENTITY_PLAYER_LEVELUP;
            case 4->Sound.BLOCK_AMETHYST_BLOCK_CHIME;
            default->Sound.UI_TOAST_CHALLENGE_COMPLETE;
        };
        p.playSound(at,sound,SoundCategory.BLOCKS,tier>=4?.45f:.34f,tier==1?1.4f:1f);
        Location effect=at.clone().add(0,1.3,0);
        // Private particles only. No firework entities, explosions, potion effects or per-player loops.
        p.spawnParticle(Particle.VILLAGER_HAPPY,effect,Math.min(14,tier*3),.40,.45,.40,0);
        if(tier>=3)p.spawnParticle(Particle.FIREWORKS_SPARK,effect,Math.min(20,tier*4),.45,.5,.45,.03);
        if(tier>=4)p.spawnParticle(Particle.TOTEM,effect,tier==5?24:12,.55,.5,.55,.03);
    }
}
