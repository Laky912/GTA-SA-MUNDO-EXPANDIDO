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
import org.bukkit.entity.Projectile;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

public class SmpCorePlugin extends JavaPlugin implements Listener, CommandExecutor {
    private YamlConfiguration stats, money, clans;
    private File statsFile, moneyFile, clansFile;
    private final Map<UUID,Long> joined = new HashMap<UUID,Long>();
    private final Map<String,Long> lastFight = new HashMap<String,Long>();
    private final Map<UUID,ArmorStand> tags = new HashMap<UUID,ArmorStand>();
    private final Map<UUID,Integer> tierMenuPages = new HashMap<UUID,Integer>();
    private final Set<UUID> clanChatMode = new HashSet<UUID>();
    private final Set<UUID> pendingClanCreate = new HashSet<UUID>();
    private static final String TIER_MENU_TITLE = ChatColor.DARK_AQUA+"Tier List SMP";
    private static final String CLAN_MENU_TITLE = ChatColor.DARK_AQUA+"Menu de clanes";
    private static final String CLAN_MEMBERS_TITLE = ChatColor.DARK_AQUA+"Miembros del clan";
    private static final String CLAN_BANK_TITLE = ChatColor.DARK_GREEN+"Banco del clan";
    private static final String CLAN_ALLIES_TITLE = ChatColor.DARK_AQUA+"Aliados del clan";
    private static final String CLAN_TOP_TITLE = ChatColor.GOLD+"Top clanes SMP";

    public void onEnable() {
        saveDefaultConfig();
        statsFile = new File(getDataFolder(),"stats.yml");
        moneyFile = new File(getDataFolder(),"economy.yml");
        clansFile = new File(getDataFolder(),"clans.yml");
        stats = YamlConfiguration.loadConfiguration(statsFile);
        money = YamlConfiguration.loadConfiguration(moneyFile);
        clans = YamlConfiguration.loadConfiguration(clansFile);
        for (Player p : Bukkit.getOnlinePlayers()) startTracking(p);
        Bukkit.getPluginManager().registerEvents(this,this);
        for (String c : Arrays.asList("elo","stats","topelo","bal","pay","smp","tier","tierlist","set","clan","cc")) {
            PluginCommand command = getCommand(c);
            if (command != null) command.setExecutor(this);
        }
        new BukkitRunnable(){ public void run(){ for(Player p:Bukkit.getOnlinePlayers()) updateTag(p); } }.runTaskTimer(this,1L,1L);
        getLogger().info("SMP-Core listo para Paper 1.12.2 / Java 8");
    }
    public void onDisable(){ for(Player p:Bukkit.getOnlinePlayers()) stopTracking(p); saveAll(); removeTags(); }
    private String path(Player p,String key){ return p.getUniqueId()+"."+key; }
    private String path(UUID id,String key){ return id.toString()+"."+key; }
    private void startTracking(Player p){ joined.put(p.getUniqueId(),System.currentTimeMillis()); stats.set(path(p,"name"),p.getName()); if(!money.contains(p.getUniqueId().toString())) money.set(p.getUniqueId().toString(),getConfig().getDouble("economy.starting-balance",500)); }
    private void stopTracking(Player p){
        Long t=joined.remove(p.getUniqueId());
        if(t!=null) stats.set(path(p,"minutes"),stats.getLong(path(p,"minutes"),0)+((System.currentTimeMillis()-t)/60000L));
        ArmorStand stand=tags.remove(p.getUniqueId());
        if(stand!=null){
            if(p.getPassenger()==stand)p.eject();
            if(!stand.isDead())stand.remove();
        }
    }
    @EventHandler public void onJoin(PlayerJoinEvent e){
        final Player p=e.getPlayer();
        startTracking(p);
        new BukkitRunnable(){public void run(){if(p.isOnline())updateTag(p);}}.runTaskLater(this,2L);
    }
    @EventHandler public void onQuit(PlayerQuitEvent e){
        UUID id=e.getPlayer().getUniqueId();
        clanChatMode.remove(id);
        pendingClanCreate.remove(id);
        stopTracking(e.getPlayer());
        saveAll();
    }
    @EventHandler public void onRespawn(PlayerRespawnEvent e){
        final Player p=e.getPlayer();
        new BukkitRunnable(){public void run(){if(p.isOnline())updateTag(p);}}.runTaskLater(this,1L);
    }
    @EventHandler public void onWorldChange(PlayerChangedWorldEvent e){
        final Player p=e.getPlayer();
        new BukkitRunnable(){public void run(){if(p.isOnline())updateTag(p);}}.runTaskLater(this,1L);
    }
    @EventHandler public void onPlayerTeleport(PlayerTeleportEvent e){
        final Player p=e.getPlayer();
        new BukkitRunnable(){public void run(){if(p.isOnline())updateTag(p);}}.runTaskLater(this,1L);
    }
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
        UUID id=p.getUniqueId();
        if(!getConfig().getBoolean("nametag.enabled",true)){
            ArmorStand old=tags.remove(id);
            if(old!=null&&!old.isDead())old.remove();
            return;
        }

        ArmorStand info=tags.get(id);
        if(info==null||info.isDead()||!info.getWorld().equals(p.getWorld())){
            if(info!=null&&!info.isDead())info.remove();
            // Keep the actual Minecraft player nameplate as the first line.
            // This single invisible stand renders the information just under it.
            double infoOffset=getConfig().getDouble("nametag.info-offset",0.68);
            info=p.getWorld().spawn(p.getLocation().clone().add(0,infoOffset,0),ArmorStand.class);
            info.setVisible(false);
            info.setGravity(false);
            info.setSmall(true);
            info.setMarker(false);
            info.setBasePlate(false);
            info.setArms(false);
            info.setCustomNameVisible(true);
            info.setCanPickupItems(false);
            info.setRemoveWhenFarAway(false);
            tags.put(id,info);
        }

        String clanKey=getClanKey(id);
        String clanText=clanKey==null?ChatColor.DARK_GRAY+"Sin clan":getClanColor(clanKey)+"["+getClanTag(clanKey)+"]";
        info.setCustomName(ChatColor.GREEN+getTier(p)+ChatColor.GRAY+" - "
            +ChatColor.AQUA+(getMinutes(p)/60)+"h"+ChatColor.GRAY+" - "
            +ChatColor.RED+(int)Math.ceil(p.getHealth())+"❤"+ChatColor.GRAY+" - "+clanText);

        Location target=p.getLocation().clone().add(0,getConfig().getDouble("nametag.info-offset",0.68),0);
        if(!info.getWorld().equals(p.getWorld()))info.teleport(target);
        else if(info.getLocation().distanceSquared(target)>0.0001D)info.teleport(target);
    }
    private void removeTags(){
        for(ArmorStand stand:tags.values())if(stand!=null&&!stand.isDead())stand.remove();
        tags.clear();
    }

    // --------------------------- CLAN SYSTEM ---------------------------
    private ConfigurationSection clanRoot(){
        ConfigurationSection root=clans.getConfigurationSection("clans");
        if(root==null)root=clans.createSection("clans");
        return root;
    }
    private String getClanKey(UUID playerId){
        ConfigurationSection root=clans.getConfigurationSection("clans");
        if(root==null)return null;
        for(String key:root.getKeys(false)){
            if(clans.contains("clans."+key+".members."+playerId.toString()))return key;
        }
        return null;
    }
    private String findClanKey(String tag){
        if(tag==null)return null;
        ConfigurationSection root=clans.getConfigurationSection("clans");
        if(root==null)return null;
        for(String key:root.getKeys(false)){
            if(getClanTag(key).equalsIgnoreCase(tag)||key.equalsIgnoreCase(tag))return key;
        }
        return null;
    }
    private String getClanTag(String key){return clans.getString("clans."+key+".tag",key.toUpperCase(Locale.ROOT));}
    private ChatColor getClanColor(String key){
        try{return ChatColor.valueOf(clans.getString("clans."+key+".color","GOLD").toUpperCase(Locale.ROOT));}
        catch(Exception ex){return ChatColor.GOLD;}
    }
    private String clanPrefix(String key){return getClanColor(key)+"["+getClanTag(key)+ChatColor.RESET+getClanColor(key)+"]";}
    private int clanMembers(String key){
        ConfigurationSection sec=clans.getConfigurationSection("clans."+key+".members");
        return sec==null?0:sec.getKeys(false).size();
    }
    private String clanRole(String key,UUID id){return clans.getString("clans."+key+".members."+id+".role","MEMBER");}
    private boolean clanStaff(String key,UUID id){
        String role=clanRole(key,id);
        return "LEADER".equalsIgnoreCase(role)||"OFFICER".equalsIgnoreCase(role);
    }
    private boolean clanLeader(String key,UUID id){return "LEADER".equalsIgnoreCase(clanRole(key,id));}
    private boolean validClanTag(String tag){
        return tag!=null&&tag.length()>=2&&tag.length()<=6&&tag.matches("[A-Za-z0-9_]+");
    }
    private void clanMessage(String key,String message){
        for(Player online:Bukkit.getOnlinePlayers()){
            if(key.equals(getClanKey(online.getUniqueId())))online.sendMessage(ChatColor.DARK_AQUA+"[Clan] "+message);
        }
    }
    private void createClan(Player p,String tag){
        if(getClanKey(p.getUniqueId())!=null){p.sendMessage(ChatColor.RED+"Ya perteneces a un clan.");return;}
        if(!validClanTag(tag)){p.sendMessage(ChatColor.RED+"Uso: /clan create <tag> (2-6 letras, numeros o _).");return;}
        String key=tag.toLowerCase(Locale.ROOT);
        if(clanRoot().contains(key)||findClanKey(tag)!=null){p.sendMessage(ChatColor.RED+"Ese tag ya esta ocupado.");return;}
        String base="clans."+key;
        clans.set(base+".tag",tag.toUpperCase(Locale.ROOT));
        clans.set(base+".color","GOLD");
        clans.set(base+".leader",p.getUniqueId().toString());
        clans.set(base+".description","Clan de "+p.getName());
        clans.set(base+".bank",0D);
        clans.set(base+".friendlyFire",false);
        clans.set(base+".created",System.currentTimeMillis());
        clans.set(base+".members."+p.getUniqueId()+".name",p.getName());
        clans.set(base+".members."+p.getUniqueId()+".role","LEADER");
        saveAll();updateTag(p);
        p.sendMessage(ChatColor.GREEN+"Creaste el clan "+clanPrefix(key)+ChatColor.GREEN+".");
    }
    private void clanInfo(Player viewer,String key){
        if(key==null||!clanRoot().contains(key)){viewer.sendMessage(ChatColor.RED+"Clan no encontrado.");return;}
        String base="clans."+key;
        viewer.sendMessage(ChatColor.GOLD+"========== "+clanPrefix(key)+" "+ChatColor.GOLD+"==========");
        viewer.sendMessage(ChatColor.YELLOW+"Lider: "+ChatColor.WHITE+clans.getString(base+".members."+clans.getString(base+".leader")+".name","Desconocido"));
        viewer.sendMessage(ChatColor.YELLOW+"Miembros: "+ChatColor.WHITE+clanMembers(key)+"/"+getConfig().getInt("clan.max-members",15));
        viewer.sendMessage(ChatColor.YELLOW+"ELO total: "+ChatColor.WHITE+clanTotalElo(key));
        viewer.sendMessage(ChatColor.YELLOW+"Banco: "+ChatColor.GREEN+"$"+String.format(Locale.US,"%.2f",clans.getDouble(base+".bank",0)));
        viewer.sendMessage(ChatColor.YELLOW+"Descripcion: "+ChatColor.WHITE+clans.getString(base+".description","Sin descripcion"));
        viewer.sendMessage(ChatColor.YELLOW+"Aliados: "+ChatColor.WHITE+clans.getStringList(base+".allies").size()+"  "+ChatColor.YELLOW+"Enemigos: "+ChatColor.WHITE+clans.getStringList(base+".enemies").size());
    }
    private int clanTotalElo(String key){
        ConfigurationSection members=clans.getConfigurationSection("clans."+key+".members");
        if(members==null)return 0;
        int sum=0;
        for(String uuid:members.getKeys(false))sum+=stats.getInt(uuid+".elo",0);
        return sum;
    }
    private void clanTop(Player p){
        List<String> keys=new ArrayList<String>(clanRoot().getKeys(false));
        Collections.sort(keys,new Comparator<String>(){public int compare(String a,String b){return clanTotalElo(b)-clanTotalElo(a);}});
        Inventory inv=Bukkit.createInventory(null,54,CLAN_TOP_TITLE);
        for(int i=0;i<Math.min(45,keys.size());i++){
            String key=keys.get(i);
            inv.setItem(i,menuItem(Material.BANNER,ChatColor.YELLOW+"#"+(i+1)+" "+clanPrefix(key),
                Arrays.asList(ChatColor.GRAY+"Miembros: "+clanMembers(key),ChatColor.GRAY+"ELO total: "+clanTotalElo(key),ChatColor.GRAY+"Click para ver informacion.")));
        }
        inv.setItem(49,menuItem(Material.BOOK,ChatColor.GOLD+"Top clanes",Arrays.asList(ChatColor.GRAY+"Ordenado por ELO acumulado.")));
        p.openInventory(inv);
    }
    private void openClanMenu(Player p){
        Inventory inv=Bukkit.createInventory(null,27,CLAN_MENU_TITLE);
        String key=getClanKey(p.getUniqueId());
        if(key==null){
            inv.setItem(11,menuItem(Material.BOOK_AND_QUILL,ChatColor.GREEN+"Crear un clan",Arrays.asList(ChatColor.GRAY+"Crea tu propio clan.",ChatColor.YELLOW+"Click y escribe el tag en el chat.")));
            inv.setItem(13,menuItem(Material.PAPER,ChatColor.AQUA+"Clanes disponibles",Arrays.asList(ChatColor.GRAY+"Usa /clan list para verlos.")));
            inv.setItem(15,menuItem(Material.GOLD_INGOT,ChatColor.GOLD+"Top clanes",Arrays.asList(ChatColor.GRAY+"Ver los clanes con mas ELO.")));
        }else{
            inv.setItem(4,menuItem(Material.BANNER,getClanColor(key)+getClanTag(key),Arrays.asList(ChatColor.GRAY+"Rango: "+clanRole(key,p.getUniqueId()),ChatColor.GRAY+"Miembros: "+clanMembers(key),ChatColor.GRAY+"ELO: "+clanTotalElo(key))));
            inv.setItem(10,menuItem(Material.SKULL_ITEM,ChatColor.GREEN+"Miembros",Arrays.asList(ChatColor.GRAY+"Ver integrantes del clan.")));
            inv.setItem(12,menuItem(Material.GOLD_INGOT,ChatColor.GOLD+"Banco",Arrays.asList(ChatColor.GRAY+"Saldo: $"+String.format(Locale.US,"%.2f",clans.getDouble("clans."+key+".bank",0)),ChatColor.GRAY+"Click para gestionar.")));
            inv.setItem(14,menuItem(Material.EMERALD,ChatColor.AQUA+"Aliados",Arrays.asList(ChatColor.GRAY+"Ver clanes aliados.")));
            inv.setItem(16,menuItem(Material.INK_SACK,ChatColor.LIGHT_PURPLE+"Color del clan",Arrays.asList(ChatColor.GRAY+"Actual: "+getClanColor(key)+getClanColor(key).name(),ChatColor.YELLOW+"Click para cambiar.")));
            inv.setItem(22,menuItem(Material.COMPASS,ChatColor.YELLOW+"Hogar del clan",Arrays.asList(ChatColor.GRAY+"Click para ir al home.")));
            inv.setItem(24,menuItem(Material.BOOK,ChatColor.WHITE+"Informacion",Arrays.asList(ChatColor.GRAY+"Ver datos completos del clan.")));
        }
        inv.setItem(26,menuItem(Material.BARRIER,ChatColor.RED+"Cerrar",null));
        p.openInventory(inv);
    }
    private void openClanMembers(Player p,String key){
        Inventory inv=Bukkit.createInventory(null,54,CLAN_MEMBERS_TITLE);
        ConfigurationSection members=clans.getConfigurationSection("clans."+key+".members");
        if(members!=null){
            int slot=0;
            for(String uuid:members.getKeys(false)){
                String name=clans.getString("clans."+key+".members."+uuid+".name",uuid);
                String role=clans.getString("clans."+key+".members."+uuid+".role","MEMBER");
                ItemStack head=playerHead(name,getClanColor(key)+name,Arrays.asList(ChatColor.GRAY+"Rango: "+role,ChatColor.GRAY+"ELO: "+stats.getInt(uuid+".elo",0)));
                inv.setItem(slot++,head);
                if(slot>=45)break;
            }
        }
        inv.setItem(49,menuItem(Material.ARROW,ChatColor.YELLOW+"Volver",null));
        p.openInventory(inv);
    }
    private void openClanBank(Player p,String key){
        Inventory inv=Bukkit.createInventory(null,27,CLAN_BANK_TITLE);
        inv.setItem(13,menuItem(Material.GOLD_INGOT,ChatColor.GOLD+"Banco del clan",Arrays.asList(ChatColor.GREEN+"$"+String.format(Locale.US,"%.2f",clans.getDouble("clans."+key+".bank",0)),ChatColor.GRAY+"Usa /clan deposit <cantidad>",ChatColor.GRAY+"o /clan withdraw <cantidad>.")));
        inv.setItem(11,menuItem(Material.EMERALD,ChatColor.GREEN+"Depositar $100",Arrays.asList(ChatColor.GRAY+"Aportar 100 a tu clan.")));
        inv.setItem(15,menuItem(Material.REDSTONE,ChatColor.RED+"Retirar $100",Arrays.asList(ChatColor.GRAY+"Requiere ser lider u oficial.")));
        inv.setItem(22,menuItem(Material.ARROW,ChatColor.YELLOW+"Volver",null));
        p.openInventory(inv);
    }
    private void openClanAllies(Player p,String key){
        Inventory inv=Bukkit.createInventory(null,54,CLAN_ALLIES_TITLE);
        List<String> allies=clans.getStringList("clans."+key+".allies");
        int slot=0;
        for(String ally:allies){
            if(!clanRoot().contains(ally))continue;
            inv.setItem(slot++,menuItem(Material.EMERALD,getClanColor(ally)+"["+getClanTag(ally)+"]",
                Arrays.asList(ChatColor.GRAY+"Miembros: "+clanMembers(ally),ChatColor.GRAY+"ELO: "+clanTotalElo(ally))));
            if(slot>=45)break;
        }
        inv.setItem(49,menuItem(Material.ARROW,ChatColor.YELLOW+"Volver",null));
        p.openInventory(inv);
    }
    private void refreshClanTags(String key){
        ConfigurationSection members=clans.getConfigurationSection("clans."+key+".members");
        if(members!=null)for(String id:members.getKeys(false)){
            Player online=Bukkit.getPlayer(UUID.fromString(id));
            if(online!=null)updateTag(online);
        }
    }
    private boolean isClanColor(String name){
        try{
            ChatColor color=ChatColor.valueOf(name.toUpperCase(Locale.ROOT));
            return color.isColor();
        }catch(Exception ex){return false;}
    }
    private void openCreatePrompt(Player p){
        p.closeInventory();pendingClanCreate.add(p.getUniqueId());
        p.sendMessage(ChatColor.YELLOW+"Escribe el tag de tu clan en el chat (2-6 caracteres). Escribe cancelar para salir.");
    }
    private boolean handleClanCommand(CommandSender sender,String[] args,boolean chatAlias){
        if(!(sender instanceof Player)){sender.sendMessage(ChatColor.RED+"Este comando solo se usa dentro del juego.");return true;}
        Player p=(Player)sender;
        if(chatAlias){
            if(args.length==0){p.sendMessage(ChatColor.YELLOW+"Uso: /cc <mensaje>");return true;}
            sendClanChat(p,joinArgs(args,0));return true;
        }
        if(args.length==0){openClanMenu(p);return true;}
        String sub=args[0].toLowerCase(Locale.ROOT);
        String own=getClanKey(p.getUniqueId());
        if(sub.equals("help")||sub.equals("ayuda")){
            p.sendMessage(ChatColor.GOLD+"--- Comandos de clanes ---");
            p.sendMessage(ChatColor.YELLOW+"/clan create <tag> / disband / invite <jugador> / join <tag>");
            p.sendMessage(ChatColor.YELLOW+"/clan leave / kick <jugador> / promote <jugador> / demote <jugador> / leader <jugador>");
            p.sendMessage(ChatColor.YELLOW+"/clan info [tag] / list / top / color <color> / rename <tag>");
            p.sendMessage(ChatColor.YELLOW+"/clan chat [mensaje> /cc <mensaje> / clan ally|enemy <tag>");
            p.sendMessage(ChatColor.YELLOW+"/clan sethome / home / delhome / deposit <cantidad> / withdraw <cantidad>");
            p.sendMessage(ChatColor.YELLOW+"/clan desc <texto> / pvp <on|off> / bank");
            p.sendMessage(ChatColor.GRAY+"Colores: /clan colors");
            return true;
        }
        if(sub.equals("create")){
            if(args.length<2){openCreatePrompt(p);return true;}
            createClan(p,args[1]);return true;
        }
        if(sub.equals("colors")){
            p.sendMessage(ChatColor.GOLD+"Colores: "+ChatColor.BLACK+"black, "+ChatColor.DARK_BLUE+"dark_blue, "+ChatColor.DARK_GREEN+"dark_green, "+ChatColor.DARK_AQUA+"dark_aqua, "+ChatColor.DARK_RED+"dark_red, "+ChatColor.DARK_PURPLE+"dark_purple, "+ChatColor.GOLD+"gold, "+ChatColor.GRAY+"gray, "+ChatColor.DARK_GRAY+"dark_gray, "+ChatColor.BLUE+"blue, "+ChatColor.GREEN+"green, "+ChatColor.AQUA+"aqua, "+ChatColor.RED+"red, "+ChatColor.LIGHT_PURPLE+"light_purple, "+ChatColor.YELLOW+"yellow, "+ChatColor.WHITE+"white");
            return true;
        }
        if(sub.equals("list")){
            ConfigurationSection root=clanRoot();
            p.sendMessage(ChatColor.GOLD+"Clanes ("+root.getKeys(false).size()+"):");
            for(String key:root.getKeys(false))p.sendMessage(clanPrefix(key)+ChatColor.GRAY+" - "+clanMembers(key)+" miembros - "+clanTotalElo(key)+" ELO");
            return true;
        }
        if(sub.equals("top")){clanTop(p);return true;}
        if(sub.equals("info")){
            String target=args.length>1?findClanKey(args[1]):own;
            if(target==null){p.sendMessage(ChatColor.RED+"Indica un clan o crea/une a uno.");return true;}
            clanInfo(p,target);return true;
        }
        if(sub.equals("join")||sub.equals("accept")){
            if(args.length<2){p.sendMessage(ChatColor.RED+"Uso: /clan join <tag>");return true;}
            if(own!=null){p.sendMessage(ChatColor.RED+"Ya perteneces a un clan.");return true;}
            String target=findClanKey(args[1]);
            if(target==null){p.sendMessage(ChatColor.RED+"Clan no encontrado.");return true;}
            String invitePath="invites."+p.getUniqueId()+"."+target;
            long expires=clans.getLong(invitePath,0);
            if(expires<System.currentTimeMillis()){p.sendMessage(ChatColor.RED+"No tienes una invitacion vigente de ese clan.");return true;}
            if(clanMembers(target)>=getConfig().getInt("clan.max-members",15)){p.sendMessage(ChatColor.RED+"Ese clan esta lleno.");return true;}
            clans.set(invitePath,null);
            clans.set("clans."+target+".members."+p.getUniqueId()+".name",p.getName());
            clans.set("clans."+target+".members."+p.getUniqueId()+".role","MEMBER");
            saveAll();updateTag(p);clanMessage(target,ChatColor.GREEN+p.getName()+" se unio al clan.");
            p.sendMessage(ChatColor.GREEN+"Te uniste a "+clanPrefix(target)+ChatColor.GREEN+".");return true;
        }
        if(sub.equals("deny")){
            if(args.length<2){p.sendMessage(ChatColor.RED+"Uso: /clan deny <tag>");return true;}
            String target=findClanKey(args[1]);
            if(target!=null)clans.set("invites."+p.getUniqueId()+"."+target,null);
            saveAll();p.sendMessage(ChatColor.YELLOW+"Invitacion rechazada.");return true;
        }
        if(sub.equals("invite")){
            if(own==null){p.sendMessage(ChatColor.RED+"No perteneces a un clan.");return true;}
            if(!clanStaff(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"Solo lideres y oficiales pueden invitar.");return true;}
            if(args.length<2){p.sendMessage(ChatColor.RED+"Uso: /clan invite <jugador>");return true;}
            Player target=Bukkit.getPlayerExact(args[1]);
            if(target==null){p.sendMessage(ChatColor.RED+"Ese jugador no esta conectado.");return true;}
            if(getClanKey(target.getUniqueId())!=null){p.sendMessage(ChatColor.RED+"Ese jugador ya pertenece a un clan.");return true;}
            if(clanMembers(own)>=getConfig().getInt("clan.max-members",15)){p.sendMessage(ChatColor.RED+"Tu clan alcanzo el limite de miembros.");return true;}
            long expires=System.currentTimeMillis()+getConfig().getLong("clan.invite-expire-seconds",300)*1000L;
            clans.set("invites."+target.getUniqueId()+"."+own,expires);saveAll();
            target.sendMessage(ChatColor.GREEN+p.getName()+" te invito a "+clanPrefix(own)+ChatColor.GREEN+". Usa /clan join "+getClanTag(own)+" o /clan deny "+getClanTag(own)+".");
            p.sendMessage(ChatColor.GREEN+"Invitacion enviada a "+target.getName()+".");return true;
        }
        if(sub.equals("leave")){
            if(own==null){p.sendMessage(ChatColor.RED+"No perteneces a un clan.");return true;}
            if(clanLeader(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"El lider debe transferir el liderazgo o usar /clan disband.");return true;}
            clans.set("clans."+own+".members."+p.getUniqueId(),null);saveAll();updateTag(p);
            clanMessage(own,ChatColor.YELLOW+p.getName()+" abandono el clan.");p.sendMessage(ChatColor.YELLOW+"Saliste del clan.");return true;
        }
        if(sub.equals("disband")){
            if(own==null||!clanLeader(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"Solo el lider puede disolver su clan.");return true;}
            String old=own;ConfigurationSection members=clans.getConfigurationSection("clans."+old+".members");
            List<UUID> affected=new ArrayList<UUID>();
            if(members!=null)for(String id:members.getKeys(false))try{affected.add(UUID.fromString(id));}catch(Exception ignored){}
            for(String other:new ArrayList<String>(clanRoot().getKeys(false))){
                if(other.equals(old))continue;
                List<String> allies=clans.getStringList("clans."+other+".allies");allies.remove(old);
                List<String> enemies=clans.getStringList("clans."+other+".enemies");enemies.remove(old);
                clans.set("clans."+other+".allies",allies);clans.set("clans."+other+".enemies",enemies);
            }
            for(UUID id:affected)clans.set("invites."+id,null);
            clans.set("clans."+old,null);saveAll();
            for(UUID id:affected){Player online=Bukkit.getPlayer(id);if(online!=null){updateTag(online);online.sendMessage(ChatColor.RED+"El clan fue disuelto.");}}
            return true;
        }
        if(sub.equals("kick")||sub.equals("promote")||sub.equals("demote")||sub.equals("leader")){
            if(own==null||!clanStaff(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"No tienes permisos para administrar miembros.");return true;}
            if(args.length<2){p.sendMessage(ChatColor.RED+"Indica un jugador.");return true;}
            Player target=Bukkit.getPlayerExact(args[1]);
            if(target==null||!own.equals(getClanKey(target.getUniqueId()))){p.sendMessage(ChatColor.RED+"El jugador no esta conectado o no pertenece a tu clan.");return true;}
            String role=clanRole(own,target.getUniqueId());
            if(sub.equals("leader")){
                if(!clanLeader(own,p.getUniqueId())||target.equals(p)){p.sendMessage(ChatColor.RED+"Solo el lider puede transferir el liderazgo a otro miembro.");return true;}
                clans.set("clans."+own+".members."+p.getUniqueId()+".role","OFFICER");
                clans.set("clans."+own+".members."+target.getUniqueId()+".role","LEADER");
                clans.set("clans."+own+".leader",target.getUniqueId().toString());saveAll();
                clanMessage(own,ChatColor.GOLD+target.getName()+" ahora es el lider.");return true;
            }
            if(target.equals(p)||"LEADER".equalsIgnoreCase(role)){p.sendMessage(ChatColor.RED+"No puedes aplicar esa accion a ese jugador.");return true;}
            if("OFFICER".equalsIgnoreCase(role)&&!clanLeader(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"Solo el lider puede modificar a otro oficial.");return true;}
            if(sub.equals("kick")){
                clans.set("clans."+own+".members."+target.getUniqueId(),null);saveAll();updateTag(target);
                target.sendMessage(ChatColor.RED+"Fuiste expulsado de "+clanPrefix(own)+ChatColor.RED+".");
                clanMessage(own,ChatColor.YELLOW+target.getName()+" fue expulsado.");
            }else if(sub.equals("promote")){
                if(!"MEMBER".equalsIgnoreCase(role)){p.sendMessage(ChatColor.RED+"Ese jugador ya es oficial o lider.");return true;}
                clans.set("clans."+own+".members."+target.getUniqueId()+".role","OFFICER");saveAll();
                clanMessage(own,ChatColor.GREEN+target.getName()+" ahora es oficial.");
            }else{
                if(!"OFFICER".equalsIgnoreCase(role)){p.sendMessage(ChatColor.RED+"Ese jugador no es oficial.");return true;}
                clans.set("clans."+own+".members."+target.getUniqueId()+".role","MEMBER");saveAll();
                clanMessage(own,ChatColor.YELLOW+target.getName()+" volvio a ser miembro.");
            }
            return true;
        }
        if(sub.equals("color")){
            if(own==null||!clanStaff(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"Solo lideres y oficiales pueden cambiar el color.");return true;}
            if(args.length<2||!isClanColor(args[1])){p.sendMessage(ChatColor.RED+"Color invalido. Usa /clan colors.");return true;}
            clans.set("clans."+own+".color",args[1].toUpperCase(Locale.ROOT));saveAll();refreshClanTags(own);
            clanMessage(own,ChatColor.GREEN+"El color del clan ahora es "+getClanColor(own)+args[1].toUpperCase(Locale.ROOT)+".");return true;
        }
        if(sub.equals("rename")){
            if(own==null||!clanLeader(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"Solo el lider puede cambiar el tag.");return true;}
            if(args.length<2||!validClanTag(args[1])){p.sendMessage(ChatColor.RED+"Uso: /clan rename <tag> (2-6 caracteres).");return true;}
            String other=findClanKey(args[1]);
            if(other!=null&&!other.equals(own)){p.sendMessage(ChatColor.RED+"Ese tag ya esta ocupado.");return true;}
            clans.set("clans."+own+".tag",args[1].toUpperCase(Locale.ROOT));saveAll();refreshClanTags(own);
            p.sendMessage(ChatColor.GREEN+"Nuevo tag: "+clanPrefix(own));return true;
        }
        if(sub.equals("desc")||sub.equals("description")){
            if(own==null||!clanStaff(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"Solo lideres y oficiales pueden editar la descripcion.");return true;}
            if(args.length<2){p.sendMessage(ChatColor.RED+"Uso: /clan desc <texto>");return true;}
            String desc=joinArgs(args,1);if(desc.length()>100)desc=desc.substring(0,100);
            clans.set("clans."+own+".description",desc);saveAll();p.sendMessage(ChatColor.GREEN+"Descripcion actualizada.");return true;
        }
        if(sub.equals("chat")){
            if(args.length>1){sendClanChat(p,joinArgs(args,1));return true;}
            if(own==null){p.sendMessage(ChatColor.RED+"No perteneces a un clan.");return true;}
            if(clanChatMode.contains(p.getUniqueId())){clanChatMode.remove(p.getUniqueId());p.sendMessage(ChatColor.YELLOW+"Chat de clan desactivado.");}
            else{clanChatMode.add(p.getUniqueId());p.sendMessage(ChatColor.GREEN+"Chat de clan activado. Escribe normalmente para hablar con tu clan.");}
            return true;
        }
        if(sub.equals("ally")||sub.equals("enemy")){
            if(own==null||!clanStaff(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"Solo lideres y oficiales pueden gestionar relaciones.");return true;}
            if(args.length<2){p.sendMessage(ChatColor.RED+"Indica el tag de otro clan.");return true;}
            String other=findClanKey(args[1]);
            if(other==null||other.equals(own)){p.sendMessage(ChatColor.RED+"Clan invalido.");return true;}
            String relation=sub.equals("ally")?"allies":"enemies";
            List<String> mine=clans.getStringList("clans."+own+"."+relation);
            List<String> theirs=clans.getStringList("clans."+other+"."+relation);
            boolean remove=mine.contains(other);
            if(remove){mine.remove(other);theirs.remove(own);}else{mine.add(other);theirs.add(own);}
            clans.set("clans."+own+"."+relation,mine);clans.set("clans."+other+"."+relation,theirs);
            saveAll();p.sendMessage((remove?ChatColor.YELLOW:ChatColor.GREEN)+(remove?"Relacion eliminada con ":"Relacion establecida con ")+clanPrefix(other));return true;
        }
        if(sub.equals("sethome")||sub.equals("home")||sub.equals("delhome")){
            if(own==null){p.sendMessage(ChatColor.RED+"No perteneces a un clan.");return true;}
            if(sub.equals("sethome")){
                if(!clanStaff(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"Solo lideres y oficiales pueden fijar el home.");return true;}
                Location l=p.getLocation();String base="clans."+own+".home.";
                clans.set(base+"world",l.getWorld().getName());clans.set(base+"x",l.getX());clans.set(base+"y",l.getY());clans.set(base+"z",l.getZ());clans.set(base+"yaw",l.getYaw());clans.set(base+"pitch",l.getPitch());
                saveAll();p.sendMessage(ChatColor.GREEN+"Hogar del clan establecido.");return true;
            }
            if(sub.equals("delhome")){
                if(!clanLeader(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"Solo el lider puede eliminar el home.");return true;}
                clans.set("clans."+own+".home",null);saveAll();p.sendMessage(ChatColor.YELLOW+"Hogar del clan eliminado.");return true;
            }
            String base="clans."+own+".home";
            if(!clans.contains(base+".world")){p.sendMessage(ChatColor.RED+"Tu clan no tiene un home.");return true;}
            org.bukkit.World world=Bukkit.getWorld(clans.getString(base+".world"));
            if(world==null){p.sendMessage(ChatColor.RED+"El mundo del home no esta cargado.");return true;}
            Location l=new Location(world,clans.getDouble(base+".x"),clans.getDouble(base+".y"),clans.getDouble(base+".z"),(float)clans.getDouble(base+".yaw"),(float)clans.getDouble(base+".pitch"));
            p.teleport(l);return true;
        }
        if(sub.equals("bank")){
            if(own==null){p.sendMessage(ChatColor.RED+"No perteneces a un clan.");return true;}
            openClanBank(p,own);return true;
        }
        if(sub.equals("deposit")||sub.equals("withdraw")){
            if(own==null){p.sendMessage(ChatColor.RED+"No perteneces a un clan.");return true;}
            if(sub.equals("withdraw")&&!clanStaff(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"Solo lideres y oficiales pueden retirar.");return true;}
            if(args.length<2){p.sendMessage(ChatColor.RED+"Uso: /clan "+sub+" <cantidad>");return true;}
            double amount;try{amount=Double.parseDouble(args[1]);}catch(Exception ex){amount=0;}
            if(amount<=0||Double.isNaN(amount)||Double.isInfinite(amount)){p.sendMessage(ChatColor.RED+"Cantidad invalida.");return true;}
            String bankPath="clans."+own+".bank";double bank=clans.getDouble(bankPath,0);
            if(sub.equals("deposit")){
                if(!withdraw(p,amount)){p.sendMessage(ChatColor.RED+"No tienes suficiente dinero.");return true;}
                clans.set(bankPath,bank+amount);
            }else{
                if(bank<amount){p.sendMessage(ChatColor.RED+"El banco del clan no tiene suficiente saldo.");return true;}
                clans.set(bankPath,bank-amount);deposit(p,amount);
            }
            saveAll();p.sendMessage(ChatColor.GREEN+(sub.equals("deposit")?"Depositaste ":"Retiraste ")+"$"+String.format(Locale.US,"%.2f",amount)+".");return true;
        }
        if(sub.equals("pvp")){
            if(own==null||!clanStaff(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"Solo lideres y oficiales pueden cambiar el PVP.");return true;}
            if(args.length<2||(!args[1].equalsIgnoreCase("on")&&!args[1].equalsIgnoreCase("off"))){p.sendMessage(ChatColor.RED+"Uso: /clan pvp <on|off>");return true;}
            boolean enabled=args[1].equalsIgnoreCase("on");clans.set("clans."+own+".friendlyFire",enabled);saveAll();
            clanMessage(own,ChatColor.YELLOW+"PVP entre miembros: "+(enabled?ChatColor.GREEN+"activado":ChatColor.RED+"desactivado"));return true;
        }
        p.sendMessage(ChatColor.RED+"Subcomando desconocido. Usa /clan help.");return true;
    }
    private void sendClanChat(Player p,String message){
        String key=getClanKey(p.getUniqueId());
        if(key==null){p.sendMessage(ChatColor.RED+"No perteneces a un clan.");return;}
        String formatted=ChatColor.DARK_AQUA+"[Clan] "+clanPrefix(key)+" "+ChatColor.WHITE+p.getName()+ChatColor.GRAY+": "+ChatColor.WHITE+message;
        for(Player online:Bukkit.getOnlinePlayers())if(key.equals(getClanKey(online.getUniqueId())))online.sendMessage(formatted);
    }
    private String joinArgs(String[] args,int start){
        StringBuilder b=new StringBuilder();
        for(int i=start;i<args.length;i++){if(i>start)b.append(" ");b.append(args[i]);}
        return b.toString();
    }
    @EventHandler public void onClanChat(AsyncPlayerChatEvent event){
        final Player p=event.getPlayer();
        final String message=event.getMessage();
        if(pendingClanCreate.contains(p.getUniqueId())){
            event.setCancelled(true);
            pendingClanCreate.remove(p.getUniqueId());
            Bukkit.getScheduler().runTask(this,new Runnable(){public void run(){
                if(message.equalsIgnoreCase("cancelar")){p.sendMessage(ChatColor.YELLOW+"Creacion cancelada.");return;}
                createClan(p,message.trim());
            }});
            return;
        }
        if(clanChatMode.contains(p.getUniqueId())){
            event.setCancelled(true);
            Bukkit.getScheduler().runTask(this,new Runnable(){public void run(){sendClanChat(p,message);}});
        }
    }
    @EventHandler(ignoreCancelled=true) public void onClanFriendlyFire(EntityDamageByEntityEvent event){
        if(!(event.getEntity() instanceof Player))return;
        Player victim=(Player)event.getEntity();Player attacker=null;
        if(event.getDamager() instanceof Player)attacker=(Player)event.getDamager();
        else if(event.getDamager() instanceof Projectile){
            ProjectileSource source=((Projectile)event.getDamager()).getShooter();
            if(source instanceof Player)attacker=(Player)source;
        }
        if(attacker==null)return;
        String a=getClanKey(attacker.getUniqueId()),v=getClanKey(victim.getUniqueId());
        if(a!=null&&a.equals(v)&&!clans.getBoolean("clans."+a+".friendlyFire",false))event.setCancelled(true);
    }
    @EventHandler public void onClanGuiClick(InventoryClickEvent e){
        if(!(e.getWhoClicked() instanceof Player)||e.getView()==null)return;
        Player p=(Player)e.getWhoClicked();String title=e.getView().getTitle();
        if(!Arrays.asList(CLAN_MENU_TITLE,CLAN_MEMBERS_TITLE,CLAN_BANK_TITLE,CLAN_ALLIES_TITLE,CLAN_TOP_TITLE).contains(title))return;
        e.setCancelled(true);
        int slot=e.getRawSlot();
        if(slot<0||slot>=e.getView().getTopInventory().getSize())return;
        String own=getClanKey(p.getUniqueId());
        if(title.equals(CLAN_MENU_TITLE)){
            if(slot==26){p.closeInventory();return;}
            if(own==null){if(slot==11)openCreatePrompt(p);else if(slot==15)clanTop(p);else if(slot==13)p.performCommand("clan list");return;}
            if(slot==10)openClanMembers(p,own);
            else if(slot==12)openClanBank(p,own);
            else if(slot==14)openClanAllies(p,own);
            else if(slot==16){
                if(!clanStaff(own,p.getUniqueId())){p.sendMessage(ChatColor.RED+"No puedes cambiar el color.");return;}
                List<String> colors=Arrays.asList("GOLD","GREEN","AQUA","RED","LIGHT_PURPLE","YELLOW","BLUE","WHITE","DARK_AQUA");
                int index=colors.indexOf(getClanColor(own).name());
                String next=colors.get((index+1)%colors.size());
                clans.set("clans."+own+".color",next);saveAll();refreshClanTags(own);openClanMenu(p);
            }else if(slot==22){
                if(clans.contains("clans."+own+".home.world"))p.performCommand("clan home");
                else p.sendMessage(ChatColor.RED+"Tu clan aun no tiene hogar. Usa /clan sethome.");
            }else if(slot==24)clanInfo(p,own);
        }else if(title.equals(CLAN_MEMBERS_TITLE)||title.equals(CLAN_BANK_TITLE)||title.equals(CLAN_ALLIES_TITLE)){
            if(slot==49||slot==22)openClanMenu(p);
            else if(title.equals(CLAN_BANK_TITLE)&&own!=null){
                if(slot==11)p.performCommand("clan deposit 100");
                else if(slot==15)p.performCommand("clan withdraw 100");
                openClanBank(p,own);
            }
        }else if(title.equals(CLAN_TOP_TITLE)){
            if(slot==49)p.closeInventory();
            else{
                ItemStack item=e.getCurrentItem();
                if(item!=null&&item.getType()==Material.BANNER){
                    String display=item.getItemMeta().getDisplayName();
                    for(String key:clanRoot().getKeys(false))if(display.contains(getClanTag(key))){clanInfo(p,key);break;}
                }
            }
        }
    }
    // -------------------------------------------------------------------
    private void saveAll(){
        try{
            if(stats!=null)stats.save(statsFile);
            if(money!=null)money.save(moneyFile);
            if(clans!=null)clans.save(clansFile);
        }catch(IOException ex){getLogger().severe("No se pudieron guardar los datos: "+ex.getMessage());}
    }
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
    private String getStoredName(String id){String name=stats.getString(id+".name");if(name!=null)return name;try{OfflinePlayer op=Bukkit.getOfflinePlayer(UUID.fromString(id));return op.getName()==null?id:op.getName();}catch(Exception ex){return id;}}
    private String getStoredTier(String id){String override=stats.getString(id+".tierOverride");if(override!=null)return override;return getTier(stats.getInt(id+".elo",0));}
    private int tierRank(String tier){List<String> order=Arrays.asList("LT5","HT5","LT4","HT4","LT3","HT3","LT2","HT2","LT1","HT1");return order.indexOf(tier);}

    private static final String PROFILE_TITLE=ChatColor.DARK_AQUA+"Tu progreso SMP";
    private static final String STATS_TITLE=ChatColor.DARK_AQUA+"Estadisticas SMP";
    private static final String TOP_TITLE=ChatColor.DARK_AQUA+"Top ELO SMP";
    private static final String BAL_TITLE=ChatColor.DARK_GREEN+"Tu economia";
    private static final String PAY_PLAYERS_TITLE=ChatColor.DARK_GREEN+"Enviar dinero - jugador";
    private static final String PAY_AMOUNT_TITLE=ChatColor.DARK_GREEN+"Enviar dinero - cantidad";
    private static final String PAY_CONFIRM_TITLE=ChatColor.DARK_GREEN+"Confirmar pago";
    private static final String ADMIN_PLAYERS_TITLE=ChatColor.DARK_RED+"Administrar tiers - jugador";
    private static final String ADMIN_TIER_TITLE=ChatColor.DARK_RED+"Asignar tier";
    private final Map<UUID,UUID> selectedPayTarget=new HashMap<UUID,UUID>();
    private final Map<UUID,Double> selectedPayAmount=new HashMap<UUID,Double>();
    private final Map<UUID,UUID> selectedAdminTarget=new HashMap<UUID,UUID>();
    private final Map<UUID,Integer> guiPages=new HashMap<UUID,Integer>();

    private void openProfile(Player p){
        Inventory inv=Bukkit.createInventory(null,27,PROFILE_TITLE);
        inv.setItem(10,menuItem(Material.DIAMOND,ChatColor.GOLD+"Tu tier: "+ChatColor.GREEN+getTier(p),Arrays.asList(ChatColor.GRAY+"ELO actual: "+getElo(p),ChatColor.GRAY+"Tu posicion de progreso.")));
        inv.setItem(12,menuItem(Material.EXP_BOTTLE,ChatColor.YELLOW+"ELO: "+getElo(p),Arrays.asList(ChatColor.GRAY+"Kills: "+getKills(p)," "+ChatColor.GRAY+"Muertes: "+getDeaths(p))));
        inv.setItem(14,menuItem(Material.SKULL_ITEM,ChatColor.AQUA+"Estadisticas",Arrays.asList(ChatColor.GRAY+"Horas jugadas: "+(getMinutes(p)/60),ChatColor.GRAY+"Click para ver detalles.")));
        inv.setItem(16,menuItem(Material.BOOK,ChatColor.GREEN+"Ver Tier List",Arrays.asList(ChatColor.GRAY+"Clasificacion completa del servidor.")));
        p.openInventory(inv);
    }
    private void openStats(Player viewer,Player target){
        Inventory inv=Bukkit.createInventory(null,27,STATS_TITLE);
        inv.setItem(4,playerHead(target.getName(),ChatColor.GOLD+target.getName(),Arrays.asList(ChatColor.GRAY+"Tier: "+getTier(target)," "+ChatColor.GRAY+"ELO: "+getElo(target))));
        inv.setItem(10,menuItem(Material.DIAMOND_SWORD,ChatColor.GREEN+"Kills: "+getKills(target),null));
        inv.setItem(12,menuItem(Material.REDSTONE,ChatColor.RED+"Muertes: "+getDeaths(target),null));
        inv.setItem(14,menuItem(Material.EXP_BOTTLE,ChatColor.YELLOW+"ELO: "+getElo(target),null));
        inv.setItem(16,menuItem(Material.WATCH,ChatColor.AQUA+"Tiempo jugado: "+(getMinutes(target)/60)+"h",null));
        inv.setItem(22,menuItem(Material.ARROW,ChatColor.GRAY+"Volver",null));
        viewer.openInventory(inv);
    }
    private ItemStack playerHead(String owner,String title,List<String> lore){
        ItemStack head=new ItemStack(Material.SKULL_ITEM,1,(short)3);
        SkullMeta meta=(SkullMeta)head.getItemMeta();
        meta.setOwner(owner);meta.setDisplayName(title);if(lore!=null)meta.setLore(lore);head.setItemMeta(meta);return head;
    }
    private void openTop(Player p,int page){
        List<String> ids=new ArrayList<String>();for(String id:stats.getKeys(false))if(stats.isConfigurationSection(id))ids.add(id);
        Collections.sort(ids,new Comparator<String>(){public int compare(String a,String b){return stats.getInt(b+".elo",0)-stats.getInt(a+".elo",0);}});
        int max=Math.max(0,(ids.size()-1)/45);page=Math.max(0,Math.min(page,max));
        Inventory inv=Bukkit.createInventory(null,54,TOP_TITLE);
        for(int i=page*45;i<Math.min((page+1)*45,ids.size());i++){
            String id=ids.get(i),name=getStoredName(id);int rank=i+1;
            inv.setItem(i-page*45,playerHead(name,ChatColor.YELLOW+"#"+rank+" "+ChatColor.GREEN+name,Arrays.asList(ChatColor.GRAY+"ELO: "+stats.getInt(id+".elo",0),ChatColor.GRAY+"Tier: "+getStoredTier(id))));
        }
        if(page>0)inv.setItem(45,menuItem(Material.ARROW,ChatColor.YELLOW+"Pagina anterior",null));
        inv.setItem(49,menuItem(Material.BOOK,ChatColor.GOLD+"Top ELO "+(page+1)+"/"+(max+1),Arrays.asList(ChatColor.GRAY+"Jugadores: "+ids.size())));
        if(page<max)inv.setItem(53,menuItem(Material.ARROW,ChatColor.YELLOW+"Pagina siguiente",null));
        guiPages.put(p.getUniqueId(),page);p.openInventory(inv);
    }
    private void openBalance(Player p){
        Inventory inv=Bukkit.createInventory(null,27,BAL_TITLE);
        inv.setItem(13,menuItem(Material.GOLD_INGOT,ChatColor.GOLD+"Saldo disponible",Arrays.asList(ChatColor.GREEN+"$"+String.format(Locale.US,"%.2f",getBalance(p)),ChatColor.GRAY+"Dinero de tu cuenta.")));
        inv.setItem(22,menuItem(Material.EMERALD,ChatColor.GREEN+"Enviar dinero",Arrays.asList(ChatColor.GRAY+"Selecciona un jugador para pagar.")));
        p.openInventory(inv);
    }
    private void openPayPlayers(Player p){
        Inventory inv=Bukkit.createInventory(null,54,PAY_PLAYERS_TITLE);int slot=0;
        for(Player target:Bukkit.getOnlinePlayers()){if(target.equals(p)||slot>=45)continue;inv.setItem(slot++,playerHead(target.getName(),ChatColor.GREEN+target.getName(),Arrays.asList(ChatColor.GRAY+"Click para elegir destinatario.")));}
        inv.setItem(49,menuItem(Material.BARRIER,ChatColor.RED+"Cancelar",null));p.openInventory(inv);
    }
    private void openPayAmount(Player p,Player target){
        selectedPayTarget.put(p.getUniqueId(),target.getUniqueId());
        Inventory inv=Bukkit.createInventory(null,27,PAY_AMOUNT_TITLE);
        inv.setItem(4,playerHead(target.getName(),ChatColor.GREEN+"Pagar a "+target.getName(),null));
        double[] amounts={10,50,100,250,500};
        int[] slots={10,11,12,14,15};
        for(int i=0;i<amounts.length;i++)inv.setItem(slots[i],menuItem(Material.GOLD_INGOT,ChatColor.YELLOW+"$"+(int)amounts[i],Arrays.asList(ChatColor.GRAY+"Seleccionar cantidad.")));
        inv.setItem(22,menuItem(Material.BARRIER,ChatColor.RED+"Cancelar",null));p.openInventory(inv);
    }
    private void openPayConfirm(Player p,double amount){
        UUID targetId=selectedPayTarget.get(p.getUniqueId());Player target=targetId==null?null:Bukkit.getPlayer(targetId);
        if(target==null){p.closeInventory();p.sendMessage(ChatColor.RED+"El destinatario ya no esta conectado.");return;}
        selectedPayAmount.put(p.getUniqueId(),amount);
        Inventory inv=Bukkit.createInventory(null,27,PAY_CONFIRM_TITLE);
        inv.setItem(11,menuItem(Material.EMERALD,ChatColor.GREEN+"Confirmar $"+String.format(Locale.US,"%.2f",amount),Arrays.asList(ChatColor.GRAY+"Enviar a "+target.getName(),ChatColor.GRAY+"Tu saldo: $"+String.format(Locale.US,"%.2f",getBalance(p)))));
        inv.setItem(15,menuItem(Material.BARRIER,ChatColor.RED+"Cancelar",null));p.openInventory(inv);
    }
    private void openAdminPlayers(Player p){
        Inventory inv=Bukkit.createInventory(null,54,ADMIN_PLAYERS_TITLE);int slot=0;
        for(Player target:Bukkit.getOnlinePlayers()){if(slot>=45)break;inv.setItem(slot++,playerHead(target.getName(),ChatColor.GREEN+target.getName(),Arrays.asList(ChatColor.GRAY+"Tier actual: "+getTier(target),ChatColor.YELLOW+"Click para administrar.")));}
        inv.setItem(49,menuItem(Material.BARRIER,ChatColor.RED+"Cerrar",null));p.openInventory(inv);
    }
    private void openAdminTier(Player p,Player target){
        selectedAdminTarget.put(p.getUniqueId(),target.getUniqueId());
        Inventory inv=Bukkit.createInventory(null,36,ADMIN_TIER_TITLE);
        String[] tiers={"LT5","HT5","LT4","HT4","LT3","HT3","LT2","HT2","LT1","HT1"};
        for(int i=0;i<tiers.length;i++)inv.setItem(i,menuItem(Material.DIAMOND,ChatColor.GREEN+tiers[i],Arrays.asList(ChatColor.GRAY+"Asignar este tier a "+target.getName())));
        inv.setItem(22,menuItem(Material.BARRIER,ChatColor.RED+"Quitar tier manual",Arrays.asList(ChatColor.GRAY+"Volver al tier calculado por ELO.")));
        inv.setItem(31,menuItem(Material.ARROW,ChatColor.YELLOW+"Volver",null));p.openInventory(inv);
    }
    @EventHandler public void onSmpGuiClick(InventoryClickEvent e){
        if(!(e.getWhoClicked() instanceof Player)||e.getView()==null)return;
        final Player p=(Player)e.getWhoClicked();String title=e.getView().getTitle();
        if(!Arrays.asList(PROFILE_TITLE,STATS_TITLE,TOP_TITLE,BAL_TITLE,PAY_PLAYERS_TITLE,PAY_AMOUNT_TITLE,PAY_CONFIRM_TITLE,ADMIN_PLAYERS_TITLE,ADMIN_TIER_TITLE,TIER_MENU_TITLE).contains(title))return;
        e.setCancelled(true);int slot=e.getRawSlot();if(slot<0||slot>=e.getView().getTopInventory().getSize())return;
        if(title.equals(PROFILE_TITLE)){
            if(slot==14)openStats(p,p);else if(slot==16)openTierList(p,0);
        }else if(title.equals(STATS_TITLE)){if(slot==22)openProfile(p);}
        else if(title.equals(TOP_TITLE)){int page=guiPages.containsKey(p.getUniqueId())?guiPages.get(p.getUniqueId()):0;if(slot==45&&page>0)openTop(p,page-1);else if(slot==53)openTop(p,page+1);else if(slot==49)p.closeInventory();}
        else if(title.equals(BAL_TITLE)){if(slot==22)openPayPlayers(p);}
        else if(title.equals(PAY_PLAYERS_TITLE)){
            if(slot==49){p.closeInventory();return;}ItemStack item=e.getCurrentItem();if(item==null||item.getType()!=Material.SKULL_ITEM)return;
            SkullMeta meta=(SkullMeta)item.getItemMeta();Player target=meta.getOwner()==null?null:Bukkit.getPlayerExact(meta.getOwner());if(target!=null)openPayAmount(p,target);
        }else if(title.equals(PAY_AMOUNT_TITLE)){
            if(slot==22){p.closeInventory();return;}double[] amounts={10,50,100,250,500};int[] slots={10,11,12,14,15};
            for(int i=0;i<slots.length;i++)if(slot==slots[i]){openPayConfirm(p,amounts[i]);return;}
        }else if(title.equals(PAY_CONFIRM_TITLE)){
            if(slot==15){selectedPayTarget.remove(p.getUniqueId());selectedPayAmount.remove(p.getUniqueId());p.closeInventory();return;}
            if(slot==11){UUID id=selectedPayTarget.get(p.getUniqueId());Player target=id==null?null:Bukkit.getPlayer(id);Double amount=selectedPayAmount.get(p.getUniqueId());
                if(target==null||amount==null||target.equals(p)||!withdraw(p,amount)){p.closeInventory();p.sendMessage(ChatColor.RED+"Pago cancelado: saldo insuficiente o jugador desconectado.");return;}
                deposit(target,amount);saveAll();p.closeInventory();p.sendMessage(ChatColor.GREEN+"Enviaste $"+String.format(Locale.US,"%.2f",amount)+" a "+target.getName()+".");target.sendMessage(ChatColor.GREEN+"Recibiste $"+String.format(Locale.US,"%.2f",amount)+" de "+p.getName()+".");selectedPayTarget.remove(p.getUniqueId());selectedPayAmount.remove(p.getUniqueId());
            }
        }else if(title.equals(ADMIN_PLAYERS_TITLE)){
            if(slot==49){p.closeInventory();return;}ItemStack item=e.getCurrentItem();if(item==null||item.getType()!=Material.SKULL_ITEM)return;
            SkullMeta meta=(SkullMeta)item.getItemMeta();Player target=meta.getOwner()==null?null:Bukkit.getPlayerExact(meta.getOwner());if(target!=null)openAdminTier(p,target);
        }else if(title.equals(ADMIN_TIER_TITLE)){
            UUID id=selectedAdminTarget.get(p.getUniqueId());Player target=id==null?null:Bukkit.getPlayer(id);
            if(slot==31){openAdminPlayers(p);return;}if(target==null){p.closeInventory();p.sendMessage(ChatColor.RED+"Jugador desconectado.");return;}
            if(slot>=0&&slot<10){String[] tiers={"LT5","HT5","LT4","HT4","LT3","HT3","LT2","HT2","LT1","HT1"};setManualTier(target.getUniqueId(),target.getName(),tiers[slot]);updateTag(target);p.closeInventory();p.sendMessage(ChatColor.GREEN+"Tier "+tiers[slot]+" asignado a "+target.getName()+".");}
            else if(slot==22){clearManualTier(target.getUniqueId());updateTag(target);p.closeInventory();p.sendMessage(ChatColor.GREEN+"Tier manual eliminado para "+target.getName()+".");}
        }else if(title.equals(TIER_MENU_TITLE)){int page=tierMenuPages.containsKey(p.getUniqueId())?tierMenuPages.get(p.getUniqueId()):0;if(slot==45&&page>0)openTierList(p,page-1);else if(slot==53)openTierList(p,page+1);else if(slot==49)p.closeInventory();}
    }

    public boolean onCommand(CommandSender s,Command c,String label,String[] args){
        String cmd=c.getName().toLowerCase(Locale.ROOT);
        if(cmd.equals("clan"))return handleClanCommand(s,args,false);
        if(cmd.equals("cc"))return handleClanCommand(s,args,true);
        if(cmd.equals("smp")){if(!s.hasPermission("smp.admin")){s.sendMessage(ChatColor.RED+"Sin permiso.");return true;}reloadConfig();s.sendMessage(ChatColor.GREEN+"Configuracion SMP recargada.");return true;}
        if(cmd.equals("set")){
            if(!s.isOp()){s.sendMessage(ChatColor.RED+"Este comando es exclusivo para operadores (OP).");return true;}
            if(!(s instanceof Player)){s.sendMessage("Solo jugadores pueden abrir el menu administrativo.");return true;}
            Player p=(Player)s;
            if(args.length==3&&args[0].equalsIgnoreCase("tier")){String tier=args[2].toUpperCase(Locale.ROOT);if(!isValidTier(tier)){p.sendMessage(ChatColor.RED+"Tier invalido.");return true;}Player target=Bukkit.getPlayerExact(args[1]);if(target==null){p.sendMessage(ChatColor.RED+"Para asignar desde comando, el jugador debe estar conectado. Usa /set para abrir el menu.");return true;}setManualTier(target.getUniqueId(),target.getName(),tier);updateTag(target);p.sendMessage(ChatColor.GREEN+"Tier "+tier+" asignado a "+target.getName()+".");return true;}
            if(args.length==2&&args[0].equalsIgnoreCase("tierreset")){Player target=Bukkit.getPlayerExact(args[1]);if(target==null){p.sendMessage(ChatColor.RED+"Jugador desconectado. Usa /set para abrir el menu.");return true;}clearManualTier(target.getUniqueId());updateTag(target);p.sendMessage(ChatColor.GREEN+"Tier manual eliminado.");return true;}
            openAdminPlayers(p);return true;
        }
        if(cmd.equals("tierlist")){if(s instanceof Player)openTierList((Player)s,0);else s.sendMessage("Este menu solo puede abrirse dentro del juego.");return true;}
        if(!(s instanceof Player)){s.sendMessage("Solo jugadores.");return true;}Player p=(Player)s;
        if(cmd.equals("tier")){if(args.length>0&&args[0].equalsIgnoreCase("set")){if(!p.isOp()){p.sendMessage(ChatColor.RED+"Solo OP puede administrar tiers.");return true;}if(args.length==3){Player target=Bukkit.getPlayerExact(args[1]);String tier=args[2].toUpperCase(Locale.ROOT);if(target==null||!isValidTier(tier)){p.sendMessage(ChatColor.RED+"Jugador o tier invalido. Usa /tier set para abrir el menu.");return true;}setManualTier(target.getUniqueId(),target.getName(),tier);updateTag(target);p.sendMessage(ChatColor.GREEN+"Tier "+tier+" asignado.");}else openAdminPlayers(p);return true;}openProfile(p);return true;}
        if(cmd.equals("elo")){openProfile(p);return true;}
        if(cmd.equals("stats")){Player target=args.length>0?Bukkit.getPlayerExact(args[0]):p;if(target==null){p.sendMessage(ChatColor.RED+"Jugador no encontrado o desconectado.");return true;}openStats(p,target);return true;}
        if(cmd.equals("topelo")){openTop(p,0);return true;}
        if(cmd.equals("bal")){openBalance(p);return true;}
        if(cmd.equals("pay")){if(args.length>=2){Player target=Bukkit.getPlayerExact(args[0]);double amount;try{amount=Double.parseDouble(args[1]);}catch(Exception ex){amount=0;}if(target==null||target.equals(p)||amount<=0||!withdraw(p,amount)){p.sendMessage(ChatColor.RED+"Jugador o cantidad invalida, o saldo insuficiente.");return true;}deposit(target,amount);saveAll();p.sendMessage(ChatColor.GREEN+"Enviaste $"+amount+" a "+target.getName());target.sendMessage(ChatColor.GREEN+"Recibiste $"+amount+" de "+p.getName());return true;}openPayPlayers(p);return true;}
        return false;
    }
}
