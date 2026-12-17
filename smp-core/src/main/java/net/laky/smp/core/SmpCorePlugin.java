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
    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event){
        Location from=event.getFrom(),to=event.getTo();
        if(to==null)return;
        if(from.getWorld().equals(to.getWorld())&&from.getX()==to.getX()&&from.getY()==to.getY()&&from.getZ()==to.getZ())return;
        syncTagLocation(event.getPlayer());
    }
    private void syncTagLocation(Player p){
        List<ArmorStand> stands=tags.get(p.getUniqueId());
        if(stands==null||stands.size()!=2)return;
        ArmorStand name=stands.get(0),info=stands.get(1);
        if(name==null||info==null||name.isDead()||info.isDead()||!name.getWorld().equals(p.getWorld())){
            for(ArmorStand stand:stands)if(stand!=null&&!stand.isDead())stand.remove();
            tags.remove(p.getUniqueId());
            updateTag(p);
            return;
        }
        Location base=p.getLocation();
        name.teleport(base.clone().add(0,2.12,0));
        info.teleport(base.clone().add(0,1.82,0));
    }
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
