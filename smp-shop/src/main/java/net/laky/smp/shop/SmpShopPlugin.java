package net.laky.smp.shop;

import java.util.*;
import net.laky.smp.core.SmpCorePlugin;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

public class SmpShopPlugin extends JavaPlugin implements Listener,CommandExecutor {
    private SmpCorePlugin core;
    private final Material[] goods={Material.DIAMOND,Material.EMERALD,Material.GOLD_INGOT,Material.IRON_INGOT,Material.COOKED_BEEF,Material.WHEAT,Material.CARROT,Material.POTATO,Material.LOG,Material.COBBLESTONE};
    public void onEnable(){saveDefaultConfig();core=(SmpCorePlugin)Bukkit.getPluginManager().getPlugin("SMP-Core");getCommand("shop").setExecutor(this);getCommand("sell").setExecutor(this);Bukkit.getPluginManager().registerEvents(this,this);getLogger().info("SMP-Shop listo.");}
    private ItemStack icon(Material m,String name,String lore){ItemStack item=new ItemStack(m);ItemMeta meta=item.getItemMeta();meta.setDisplayName(ChatColor.GREEN+name);meta.setLore(Arrays.asList(ChatColor.GRAY+lore));item.setItemMeta(meta);return item;}
    private void open(Player p){Inventory inv=Bukkit.createInventory(null,27,ChatColor.DARK_GREEN+"Tienda SMP");for(int i=0;i<goods.length;i++){Material m=goods[i];double buy=getConfig().getDouble("shop."+m.name(),-1),sell=getConfig().getDouble("prices."+m.name(),-1);inv.setItem(i,icon(m,m.name().replace('_',' '),"Comprar $"+buy+" | Vender $"+sell));}inv.setItem(22,icon(Material.BARRIER,"Cerrar","Cierra la tienda"));p.openInventory(inv);}
    public boolean onCommand(CommandSender sender,Command cmd,String label,String[] args){
        if(!(sender instanceof Player)){sender.sendMessage("Solo jugadores.");return true;}Player p=(Player)sender;
        if(cmd.getName().equalsIgnoreCase("shop")){open(p);return true;}
        if(cmd.getName().equalsIgnoreCase("sell")){int sold=0;double total=0;for(ItemStack item:p.getInventory().getContents()){if(item==null||item.getType()==Material.AIR)continue;double price=getConfig().getDouble("prices."+item.getType().name(),-1);if(price>0){sold+=item.getAmount();total+=price*item.getAmount();item.setAmount(0);}}if(sold==0){p.sendMessage(ChatColor.RED+"No tienes objetos que se puedan vender.");return true;}core.deposit(p,total);p.sendMessage(ChatColor.GREEN+"Vendiste "+sold+" objetos por $"+String.format(Locale.US,"%.2f",total));return true;}return false;
    }
    @EventHandler public void click(InventoryClickEvent e){
        if(!(e.getWhoClicked() instanceof Player)||e.getView().getTitle()==null||!e.getView().getTitle().equals(ChatColor.DARK_GREEN+"Tienda SMP"))return;
        e.setCancelled(true);if(e.getRawSlot()<0||e.getRawSlot()>=27)return;Player p=(Player)e.getWhoClicked();int slot=e.getRawSlot();if(slot==22){p.closeInventory();return;}if(slot>=goods.length)return;
        Material m=goods[slot];double price=getConfig().getDouble("shop."+m.name(),-1);if(price<=0)return;
        if(!core.withdraw(p,price)){p.sendMessage(ChatColor.RED+"No tienes suficiente dinero.");return;}
        HashMap<Integer,ItemStack> left=p.getInventory().addItem(new ItemStack(m,1));if(!left.isEmpty()){core.deposit(p,price);p.sendMessage(ChatColor.RED+"No tienes espacio en el inventario.");return;}
        p.sendMessage(ChatColor.GREEN+"Compraste "+m.name()+" por $"+price);
    }
}