package net.laky.smp.core;

import java.io.File;
import java.io.IOException;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Player;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.event.inventory.InventoryClickEvent;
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
    private final Map<UUID,List<ArmorStand>> tags = new HashMap<UUID,List<ArmorStand>>();
    private final Map<UUID,Integer> tierMenuPages = new HashMap<UUID,Integer>();
    private static final String TIER_MENU_TITLE = ChatColor.DARK_AQUA+"Tier List SMP";

    public void onEnable() {
        saveDefaultConfig();
        statsFile = new File(getDataFolder(),"stats.yml");
        moneyFile = new File(getDataFolder(),"economy.yml");
        stats = YamlConfiguration.loadConfiguration(statsFile);
        money = YamlConfiguration.loadConfiguration(moneyFile);
        for (Player p : Bukkit.getOnlinePlayers()) startTracking(p);
        Bukkit.getPluginManager().registerEvents(this,this);
        for (String c : Arrays.asList("elo","stats","topelo","bal","pay","smp","tier","tierlist","set")) {
            PluginCommand command = getCommand(c);
            if (command != null) command.setExecutor(this);
        }
        long period = Math.max(20L,getConfig().getLong("nametag.update-ticks",40));
        new BukkitRunnable(){ public void run(){ for(Player p:Bukkit.getOnlinePlayers()) updateTag(p); } }.runTaskTimer(this,20L,period);
        getLogger().info("SMP-Core listo para Paper 1.12.2 / Java 8");
    }
    public void onDisable(){ for(Player p:Bukkit.getOnlinePlayers()) stopTracking(p); saveAll(); removeTags(); }
    private String path(Player p,String key){ return p.getUniqueId()+"."+key; }
    private String path(UUID id,String key){ return id.toString()+"."+key; }
    private void startTracking(Player p){ joined.put(p.getUniqueId(),System.currentTimeMillis()); stats.set(path(p,"name"),p.getName()); if(!money.contains(p.getUniqueId().toString())) money.set(p.getUniqueId().toString(),getConfig().getDouble("economy.starting-balance",500)); }
    private void stopTracking(Player p){ Long t=joined.remove(p.getUniqueId()); if(t!=null) stats.set(path(p,"minutes"),stats.getLong(path(p,"minutes"),0)+((System.currentTimeMillis()-t)/60000L)); List<ArmorStand> stands=tags.remove(p.getUniqueId()); if(stands!=null)for(ArmorStand stand:stands)if(stand!=null&&!stand.isDead())stand.remove(); }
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
        ConfigurationSection section=getConfig().getConfigurationSection("tiers");
        if(section==null)return result;
        for(String tier:section.getKeys(false)){int req=getConfig().getInt("tiers."+tier);if(elo>=req&&req>best){best=req;result=tier;}}
        return result;
    }
    public String getTier(Player p){String override=stats.getString(path(p,"tierOverride"));return override==null||override.trim().isEmpty()?getTier(getElo(p)):override;}
    private boolean isValidTier(String tier){ConfigurationSection section=getConfig().getConfigurationSection("tiers");return section!=null&&section.contains(tier.toUpperCase(Locale.ROOT));}
    private void setManualTier(UUID id,String name,String tier){stats.set(path(id,"name"),name);stats.set(path(id,"tierOverride"),tier.toUpperCase(Locale.ROOT));saveAll();}
    private void clearManualTier(UUID id){stats.set(path(id,"tierOverride"),null);saveAll();}
    public double getBalance(Player p){return money.getDouble(p.getUniqueId().toString(),getConfig().getDouble("economy.starting-balance",500));}
    public void setBalance(Player p,double amount){money.set(p.getUniqueId().toString(),Math.max(0,amount));}
    public boolean withdraw(Player p,double amount){if(amount<0||getBalance(p)<amount)return false;setBalance(p,getBalance(p)-amount);return true;}
    public void deposit(Player p,double amount){if(amount>0)setBalance(p,getBalance(p)+amount);}
    private void updateTag(Player p){
        if(!getConfig().getBoolean("nametag.enabled",true))return;
        List<ArmorStand> stands=tags.get(p.getUniqueId());
        if(stands==null||stands.size()!=2||stands.get(0).isDead()||stands.get(1).isDead()){
            if(stands!=null)for(ArmorStand old:stands)if(old!=null&&!old.isDead())old.remove();
            stands=new ArrayList<ArmorStand>();
            Location base=p.getLocation();
            ArmorStand name=p.getWorld().spawn(base.clone().add(0,2.12,0),ArmorStand.class);
            ArmorStand info=p.getWorld().spawn(base.clone().add(0,1.82,0),ArmorStand.class);
            for(ArmorStand stand:Arrays.asList(name,info)){
                stand.setVisible(false);
                stand.setGravity(false);
                stand.setSmall(true);
                stand.setCustomNameVisible(true);
                stand.setCanPickupItems(false);
                stand.setRemoveWhenFarAway(false);
            }
            stands.add(name);
            stands.add(info);
            tags.put(p.getUniqueId(),stands);
        }
        ArmorStand name=stands.get(0),info=stands.get(1);
        name.setCustomName(ChatColor.WHITE+ p.getName());
        info.setCustomName(ChatColor.GREEN+getTier(p)+ChatColor.GRAY+" - "+ChatColor.AQUA+(getMinutes(p)/60)+"h "+ChatColor.RED+"❤ "+(int)Math.ceil(p.getHealth()));
        if(name.getWorld().equals(p.getWorld())){
            Location base=p.getLocation();
            name.teleport(base.clone().add(0,2.12,0));
            info.teleport(base.clone().add(0,1.82,0));
        }else{
            for(ArmorStand stand:stands)if(!stand.isDead())stand.remove();
            tags.remove(p.getUniqueId());
        }
    }
    private void removeTags(){
        for(List<ArmorStand> stands:tags.values())if(stands!=null)for(ArmorStand stand:stands)if(stand!=null&&!stand.isDead())stand.remove();
        tags.clear();
    }
    private void saveAll(){try{if(stats!=null)stats.save(statsFile);if(money!=null)money.save(moneyFile);}catch(IOException ex){getLogger().severe("No se pudieron guardar los datos: "+ex.getMessage());}}
    private List<String> getTierSortedIds(){
        List<String> ids=new ArrayList<String>();
        for(String id:stats.getKeys(false))if(stats.isConfigurationSection(id))ids.add(id);
        Collections.sort(ids,new Comparator<String>(){public int compare(String a,String b){
            int rankA=tierRank(getStoredTier(a)),rankB=tierRank(getStoredTier(b));
            if(rankA!=rankB)return rankB-rankA;
            return getStoredName(a).compareToIgnoreCase(getStoredName(b));
        }});
        return ids;
    }
    private ItemStack menuItem(Material material,String name,List<String> lore){
        ItemStack item=new ItemStack(material);
        ItemMeta meta=item.getItemMeta();
        meta.setDisplayName(name);
        if(lore!=null)meta.setLore(lore);
        item.setItemMeta(meta);
        return item;
    }
    private void openTierList(Player player,int page){
        List<String> ids=getTierSortedIds();
        int maxPage=Math.max(0,(ids.size()-1)/45);
        page=Math.max(0,Math.min(page,maxPage));
        Inventory inv=Bukkit.createInventory(null,54,TIER_MENU_TITLE);
        int start=page*45,end=Math.min(start+45,ids.size());
        for(int i=start;i<end;i++){
            String id=ids.get(i),name=getStoredName(id),tier=getStoredTier(id);
            ItemStack head=new ItemStack(Material.SKULL_ITEM,1,(short)3);
            SkullMeta meta=(SkullMeta)head.getItemMeta();
            meta.setOwner(name);
            meta.setDisplayName(ChatColor.GREEN+name+ChatColor.DARK_GRAY+" » "+ChatColor.GOLD+tier);
            List<String> lore=new ArrayList<String>();
            lore.add(ChatColor.GRAY+"ELO: "+ChatColor.YELLOW+stats.getInt(id+".elo",0));
            lore.add(ChatColor.GRAY+"Kills: "+ChatColor.GREEN+stats.getInt(id+".kills",0));
            lore.add(ChatColor.GRAY+"Muertes: "+ChatColor.RED+stats.getInt(id+".deaths",0));
            lore.add(ChatColor.GRAY+"Tiempo: "+ChatColor.AQUA+(stats.getLong(id+".minutes",0)/60)+" horas");
            if(stats.getString(id+".tierOverride")!=null)lore.add(ChatColor.LIGHT_PURPLE+"Tier asignado manualmente");
            meta.setLore(lore);
            head.setItemMeta(meta);
            inv.setItem(i-start,head);
        }
        if(page>0)inv.setItem(45,menuItem(Material.ARROW,ChatColor.YELLOW+"Pagina anterior",Arrays.asList(ChatColor.GRAY+"Volver a la pagina "+page)));
        inv.setItem(49,menuItem(Material.BOOK,ChatColor.GOLD+"Pagina "+(page+1)+"/"+(maxPage+1),Arrays.asList(ChatColor.GRAY+"Jugadores registrados: "+ids.size(),ChatColor.GRAY+"Ordenados por tier.")));
        if(page<maxPage)inv.setItem(53,menuItem(Material.ARROW,ChatColor.YELLOW+"Pagina siguiente",Arrays.asList(ChatColor.GRAY+"Ir a la pagina "+(page+2))));
        player.openInventory(inv);
        tierMenuPages.put(player.getUniqueId(),page);
    }
    @EventHandler public void onTierMenuClick(InventoryClickEvent event){
        if(!(event.getWhoClicked() instanceof Player))return;
        if(event.getView()==null||!TIER_MENU_TITLE.equals(event.getView().getTitle()))return;
        event.setCancelled(true);
        Player player=(Player)event.getWhoClicked();
        int page=tierMenuPages.containsKey(player.getUniqueId())?tierMenuPages.get(player.getUniqueId()):0;
        if(event.getRawSlot()==45&&page>0)openTierList(player,page-1);
        else if(event.getRawSlot()==53)openTierList(player,page+1);
        else if(event.getRawSlot()==49)player.closeInventory();
    }
    private String getStoredName(String id){String name=stats.getString(id+".name");if(name!=null)return name;try{OfflinePlayer op=Bukkit.getOfflinePlayer(UUID.fromString(id));return op.getName()==null?id:op.getName();}catch(Exception ex){return id;}}
    private String getStoredTier(String id){String override=stats.getString(id+".tierOverride");if(override!=null)return override;return getTier(stats.getInt(id+".elo",0));}
    private int tierRank(String tier){List<String> order=Arrays.asList("LT5","HT5","LT4","HT4","LT3","HT3","LT2","HT2","LT1","HT1");return order.indexOf(tier);}
    public boolean onCommand(CommandSender s,Command c,String label,String[] args){
        if(c.getName().equalsIgnoreCase("smp")){if(!s.hasPermission("smp.admin")){s.sendMessage(ChatColor.RED+"Sin permiso.");return true;}reloadConfig();s.sendMessage(ChatColor.GREEN+"Configuracion SMP recargada.");return true;}
        if(c.getName().equalsIgnoreCase("set")){
            if(!s.isOp()){s.sendMessage(ChatColor.RED+"Este comando es exclusivo para operadores (OP).");return true;}
            if(args.length==3&&args[0].equalsIgnoreCase("tier")){
                String targetName=args[1],tier=args[2].toUpperCase(Locale.ROOT);
                if(!isValidTier(tier)){s.sendMessage(ChatColor.RED+"Tier invalido. Usa: LT5, HT5, LT4, HT4, LT3, HT3, LT2, HT2, LT1 o HT1.");return true;}
                Player online=Bukkit.getPlayerExact(targetName);OfflinePlayer target=online!=null?online:Bukkit.getOfflinePlayer(targetName);
                if(target.getUniqueId()==null){s.sendMessage(ChatColor.RED+"Jugador no encontrado.");return true;}
                setManualTier(target.getUniqueId(),online!=null?online.getName():(target.getName()==null?targetName:target.getName()),tier);
                if(online!=null)updateTag(online);
                s.sendMessage(ChatColor.GREEN+"Tier "+tier+" asignado a "+targetName+".");
                return true;
            }
            if(args.length==2&&args[0].equalsIgnoreCase("tier")&&args[1].equalsIgnoreCase("reset")){
                s.sendMessage(ChatColor.RED+"Uso: /set tier <jugador> <tier>. Para quitar un tier manual: /set tierreset <jugador>.");
                return true;
            }
            if(args.length==2&&args[0].equalsIgnoreCase("tierreset")){
                OfflinePlayer target=Bukkit.getOfflinePlayer(args[1]);clearManualTier(target.getUniqueId());Player online=target.getPlayer();if(online!=null)updateTag(online);s.sendMessage(ChatColor.GREEN+"Tier manual eliminado para "+args[1]+". Ahora depende del ELO.");return true;
            }
            s.sendMessage(ChatColor.YELLOW+"Uso: /set tier <jugador> <tier>");return true;
        }
        if(c.getName().equalsIgnoreCase("tierlist")){if(s instanceof Player)openTierList((Player)s,0);else s.sendMessage("Este menu solo puede abrirse dentro del juego.");return true;}
        if(!(s instanceof Player)){s.sendMessage("Solo jugadores.");return true;}Player p=(Player)s;
        if(c.getName().equalsIgnoreCase("tier")){
            if(args.length==3&&args[0].equalsIgnoreCase("set")){
                if(!p.isOp()){p.sendMessage(ChatColor.RED+"Solo los operadores (OP) pueden usar /tier set.");return true;}
                String targetName=args[1],tier=args[2].toUpperCase(Locale.ROOT);
                if(!isValidTier(tier)){p.sendMessage(ChatColor.RED+"Tier invalido. Usa LT5, HT5, LT4, HT4, LT3, HT3, LT2, HT2, LT1 o HT1.");return true;}
                Player online=Bukkit.getPlayerExact(targetName);
                OfflinePlayer target=online!=null?online:Bukkit.getOfflinePlayer(targetName);
                if(target.getUniqueId()==null){p.sendMessage(ChatColor.RED+"Jugador no encontrado.");return true;}
                setManualTier(target.getUniqueId(),online!=null?online.getName():(target.getName()==null?targetName:target.getName()),tier);
                if(online!=null)updateTag(online);
                p.sendMessage(ChatColor.GREEN+"Tier "+tier+" asignado a "+targetName+".");
                return true;
            }
            p.sendMessage(ChatColor.GOLD+"Tu tier: "+ChatColor.GREEN+getTier(p)+ChatColor.GRAY+" | ELO: "+getElo(p));
            return true;
        }
        if(c.getName().equalsIgnoreCase("elo")){p.sendMessage(ChatColor.GOLD+"ELO: "+getElo(p)+" | Tier: "+getTier(p));return true;}
        if(c.getName().equalsIgnoreCase("stats")){Player t=args.length>0?Bukkit.getPlayer(args[0]):p;if(t==null){p.sendMessage(ChatColor.RED+"Jugador no encontrado o desconectado.");return true;}p.sendMessage(ChatColor.GOLD+"Stats de "+t.getName()+": "+ChatColor.YELLOW+"ELO "+getElo(t)+" | "+getTier(t)+" | Kills "+getKills(t)+" | Muertes "+getDeaths(t)+" | Horas "+(getMinutes(t)/60));return true;}
        if(c.getName().equalsIgnoreCase("topelo")){List<Player> online=new ArrayList<Player>(Bukkit.getOnlinePlayers());Collections.sort(online,new Comparator<Player>(){public int compare(Player a,Player b){return getElo(b)-getElo(a);}});p.sendMessage(ChatColor.GOLD+"Top ELO (jugadores conectados):");int i=0;for(Player t:online){if(i>=10)break;i++;p.sendMessage(ChatColor.YELLOW+"#"+i+" "+t.getName()+" - "+getElo(t)+" ("+getTier(t)+")");}return true;}
        if(c.getName().equalsIgnoreCase("bal")){p.sendMessage(ChatColor.GOLD+"Saldo: $"+String.format(Locale.US,"%.2f",getBalance(p)));return true;}
        if(c.getName().equalsIgnoreCase("pay")){if(args.length<2){p.sendMessage(ChatColor.RED+"Uso: /pay <jugador> <cantidad>");return true;}Player t=Bukkit.getPlayer(args[0]);double amount;try{amount=Double.parseDouble(args[1]);}catch(Exception ex){amount=0;}if(t==null||t.equals(p)||amount<=0||!withdraw(p,amount)){p.sendMessage(ChatColor.RED+"Jugador o cantidad invalida, o saldo insuficiente.");return true;}deposit(t,amount);p.sendMessage(ChatColor.GREEN+"Enviaste $"+amount+" a "+t.getName());t.sendMessage(ChatColor.GREEN+"Recibiste $"+amount+" de "+p.getName());saveAll();return true;}
        return false;
    }
}