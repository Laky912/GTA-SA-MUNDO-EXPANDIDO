package net.laky.smp.core;

import java.io.File;
import java.io.IOException;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

public class SmpCorePlugin extends JavaPlugin implements Listener, CommandExecutor {
    private YamlConfiguration stats, money;
    private File statsFile, moneyFile;
    private final Map<UUID,Long> joined = new HashMap<UUID,Long>();
    private final Map<String,Long> lastFight = new HashMap<String,Long>();
    private final Map<UUID,ArmorStand> tags = new HashMap<UUID,ArmorStand>();

    public void onEnable() {
        saveDefaultConfig();
        statsFile = new File(getDataFolder(),"stats.yml");
        moneyFile = new File(getDataFolder(),"economy.yml");
        stats = YamlConfiguration.loadConfiguration(statsFile);
        money = YamlConfiguration.loadConfiguration(moneyFile);
        for (Player p : Bukkit.getOnlinePlayers()) startTracking(p);
        Bukkit.getPluginManager().registerEvents(this,this);
        for (String c : Arrays.asList("elo","stats","topelo","bal","pay","smp")) getCommand(c).setExecutor(this);
        long period = Math.max(20L,getConfig().getLong("nametag.update-ticks",40));
        new BukkitRunnable(){ public void run(){ for(Player p:Bukkit.getOnlinePlayers()) updateTag(p); } }.runTaskTimer(this,20L,period);
        getLogger().info("SMP-Core listo para Paper 1.12.2 / Java 8");
    }
    public void onDisable(){ for(Player p:Bukkit.getOnlinePlayers()) stopTracking(p); saveAll(); removeTags(); }
    private String path(Player p,String key){ return p.getUniqueId()+"."+key; }
    private void startTracking(Player p){ joined.put(p.getUniqueId(),System.currentTimeMillis()); if(!money.contains(p.getUniqueId().toString())) money.set(p.getUniqueId().toString(),getConfig().getDouble("economy.starting-balance",500)); }
    private void stopTracking(Player p){ Long t=joined.remove(p.getUniqueId()); if(t!=null) stats.set(path(p,"minutes"),stats.getLong(path(p,"minutes"),0)+((System.currentTimeMillis()-t)/60000L)); ArmorStand a=tags.remove(p.getUniqueId()); if(a!=null&&!a.isDead())a.remove(); }
    @EventHandler public void onJoin(PlayerJoinEvent e){ startTracking(e.getPlayer()); updateTag(e.getPlayer()); }
    @EventHandler public void onQuit(PlayerQuitEvent e){ stopTracking(e.getPlayer()); saveAll(); }
    @EventHandler public void onDeath(PlayerDeathEvent e){
        Player victim=e.getEntity(); stats.set(path(victim,"deaths"),getDeaths(victim)+1);
        Player killer=victim.getKiller();
        if(killer!=null&&!killer.equals(victim)){
            String key=killer.getUniqueId()+":"+victim.getUniqueId(); long now=System.currentTimeMillis();
            long wait=getConfig().getLong("elo.same-player-cooldown-seconds",300)*1000L;
            Long last=lastFight.get(key);
            stats.set(path(killer,"kills"),getKills(killer)+1);
            if(last==null||now-last>=wait){ setElo(killer,getElo(killer)+getConfig().getInt("elo.kill",20)); setElo(victim,Math.max(getConfig().getInt("elo.minimum",0),getElo(victim)-getConfig().getInt("elo.death",10))); lastFight.put(key,now); killer.sendMessage(ChatColor.GREEN+"+"+getConfig().getInt("elo.kill",20)+" ELO por eliminar a "+victim.getName()); }
            else killer.sendMessage(ChatColor.GRAY+"ELO no otorgado: eliminaste recientemente a este jugador.");
        }
        saveAll();
    }
    public int getElo(Player p){ return stats.getInt(path(p,"elo"),0); }
    public void setElo(Player p,int v){ stats.set(path(p,"elo"),Math.max(0,v)); }
    public int getKills(Player p){return stats.getInt(path(p,"kills"),0);}
    public int getDeaths(Player p){return stats.getInt(path(p,"deaths"),0);}
    public long getMinutes(Player p){Long t=joined.get(p.getUniqueId());return stats.getLong(path(p,"minutes"),0)+(t==null?0:(System.currentTimeMillis()-t)/60000L);}
    public String getTier(int elo){
        String result="LT5"; int best=-1;
        if(getConfig().getConfigurationSection("tiers")==null)return result;
        for(String tier:getConfig().getConfigurationSection("tiers").getKeys(false)){int req=getConfig().getInt("tiers."+tier);if(elo>=req&&req>best){best=req;result=tier;}}
        return result;
    }
    public double getBalance(Player p){return money.getDouble(p.getUniqueId().toString(),getConfig().getDouble("economy.starting-balance",500));}
    public void setBalance(Player p,double amount){money.set(p.getUniqueId().toString(),Math.max(0,amount));}
    public boolean withdraw(Player p,double amount){if(amount<0||getBalance(p)<amount)return false;setBalance(p,getBalance(p)-amount);return true;}
    public void deposit(Player p,double amount){if(amount>0)setBalance(p,getBalance(p)+amount);}
    private void updateTag(Player p){
        if(!getConfig().getBoolean("nametag.enabled",true))return;
        ArmorStand a=tags.get(p.getUniqueId());
        if(a==null||a.isDead()){
            Location l=p.getLocation().clone().add(0,2.35,0);
            a=p.getWorld().spawn(l,ArmorStand.class);a.setVisible(false);a.setGravity(false);a.setSmall(true);a.setCustomNameVisible(true);
            tags.put(p.getUniqueId(),a);
        }
        a.setCustomName(ChatColor.RED+"❤ "+(int)Math.ceil(p.getHealth())+ChatColor.GRAY+" | "+ChatColor.AQUA+(getMinutes(p)/60)+"h "+ChatColor.GOLD+"| "+ChatColor.GREEN+getTier(getElo(p)));
        if(a.getWorld().equals(p.getWorld()))a.teleport(p.getLocation().clone().add(0,2.35,0));else{a.remove();tags.remove(p.getUniqueId());}
    }
    private void removeTags(){for(ArmorStand a:tags.values())if(a!=null&&!a.isDead())a.remove();tags.clear();}
    private void saveAll(){try{if(stats!=null)stats.save(statsFile);if(money!=null)money.save(moneyFile);}catch(IOException ex){getLogger().severe("No se pudieron guardar los datos: "+ex.getMessage());}}
    public boolean onCommand(CommandSender s,Command c,String label,String[] args){
        if(c.getName().equalsIgnoreCase("smp")){if(!s.hasPermission("smp.admin")){s.sendMessage(ChatColor.RED+"Sin permiso.");return true;}reloadConfig();s.sendMessage(ChatColor.GREEN+"Configuracion SMP recargada.");return true;}
        if(!(s instanceof Player)){s.sendMessage("Solo jugadores.");return true;}Player p=(Player)s;
        if(c.getName().equalsIgnoreCase("elo")){p.sendMessage(ChatColor.GOLD+"ELO: "+getElo(p)+" | Tier: "+getTier(getElo(p)));return true;}
        if(c.getName().equalsIgnoreCase("stats")){Player t=args.length>0?Bukkit.getPlayer(args[0]):p;if(t==null){p.sendMessage(ChatColor.RED+"Jugador no encontrado.");return true;}p.sendMessage(ChatColor.GOLD+"Stats de "+t.getName()+": "+ChatColor.YELLOW+"ELO "+getElo(t)+" | "+getTier(getElo(t))+" | Kills "+getKills(t)+" | Muertes "+getDeaths(t)+" | Horas "+(getMinutes(t)/60));return true;}
        if(c.getName().equalsIgnoreCase("topelo")){List<Player> online=new ArrayList<Player>(Bukkit.getOnlinePlayers());Collections.sort(online,new Comparator<Player>(){public int compare(Player a,Player b){return getElo(b)-getElo(a);}});p.sendMessage(ChatColor.GOLD+"Top ELO (jugadores conectados):");int i=0;for(Player t:online){if(i>=10)break;i++;p.sendMessage(ChatColor.YELLOW+"#"+i+" "+t.getName()+" - "+getElo(t)+" ("+getTier(getElo(t))+")");}return true;}
        if(c.getName().equalsIgnoreCase("bal")){p.sendMessage(ChatColor.GOLD+"Saldo: $"+String.format(Locale.US,"%.2f",getBalance(p)));return true;}
        if(c.getName().equalsIgnoreCase("pay")){if(args.length<2){p.sendMessage(ChatColor.RED+"Uso: /pay <jugador> <cantidad>");return true;}Player t=Bukkit.getPlayer(args[0]);double amount;try{amount=Double.parseDouble(args[1]);}catch(Exception ex){amount=0;}if(t==null||t.equals(p)||amount<=0||!withdraw(p,amount)){p.sendMessage(ChatColor.RED+"Jugador o cantidad invalida, o saldo insuficiente.");return true;}deposit(t,amount);p.sendMessage(ChatColor.GREEN+"Enviaste $"+amount+" a "+t.getName());t.sendMessage(ChatColor.GREEN+"Recibiste $"+amount+" de "+p.getName());saveAll();return true;}
        return false;
    }
}