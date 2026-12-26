package kr.smp;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

public final class SmpPlugin extends JavaPlugin {
    private Trade trade;
    private Storage storage;
    private Ranking ranking;
    private CoinFlip coinFlip;
    private Mail mail;

    @Override
    public void onDisable() {
        if (trade != null) trade.cancelAll(); // 거래창 아이템 돌려주기
        if (storage != null) storage.closeAll();
        if (coinFlip != null) coinFlip.refundAll();
        if (ranking != null) ranking.save();
        if (mail != null) mail.closeAll();
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();

        // 월드보더: 모든 월드에 적용
        for (var world : getServer().getWorlds()) {
            var border = world.getWorldBorder();
            border.setCenter(getConfig().getDouble("border.center-x"), getConfig().getDouble("border.center-z"));
            border.setSize(getConfig().getDouble("border.size", 100000));
        }

        CombatManager combat = new CombatManager(this);
        TeleportManager teleport = new TeleportManager(this, combat);
        TotemManager totem = new TotemManager(this);
        BanListener ban = new BanListener(this);
        Economy economy = new Economy(this);
        storage = new Storage(this, combat);
        Ability ability = new Ability(this, combat);
        Items items = new Items(this);
        Shop shop = new Shop(this, economy, combat, teleport, storage, ability, items);
        ranking = new Ranking(this, economy, combat);
        coinFlip = new CoinFlip(this, economy, combat, ranking);
        Spawners spawners = new Spawners(this, economy, items, ranking);
        Extras extras = new Extras(this, economy, items, shop);
        Infamy infamy = new Infamy(this, economy);
        Daily daily = new Daily(this, economy, shop);
        trade = new Trade(this, economy, combat);
        Market market = new Market(this, economy, combat);
        mail = new Mail(this);

        for (var listener : new org.bukkit.event.Listener[]{combat, teleport, totem, ban, economy, shop, trade, market, storage, ability, infamy, ranking, coinFlip, spawners, extras, mail,
                new Menu.Events(this, combat), new MainMenu(combat, shop, trade, market, storage, teleport, daily, ranking, mail)}) {
            getServer().getPluginManager().registerEvents(listener, this);
        }
        for (String name : new String[]{"home", "sethome", "delhome", "tpa", "tpaccept", "tpdeny"}) {
            getCommand(name).setExecutor(teleport);
        }
        getCommand("totemreset").setExecutor(totem);
        for (String name : new String[]{"home", "sethome", "delhome"}) {
            getCommand(name).setTabCompleter(teleport);
        }
        getCommand("pay").setExecutor(economy);
        getCommand("상점").setExecutor(shop);
        getCommand("유저상점").setExecutor(market);
        getCommand("tradeaccept").setExecutor(trade);
        getCommand("tradedeny").setExecutor(trade);
        getCommand("랭킹보더").setExecutor(ranking);
        getCommand("코인플립").setExecutor(coinFlip);
        getCommand("실명조회").setExecutor(extras);
        getCommand("공지").setExecutor(mail);
        getCommand("우편함").setExecutor(mail);

        // 1초마다: 컴뱃 남은 시간 표시, 금지 아이템 정리
        getServer().getScheduler().runTaskTimer(this, () -> {
            combat.tick();
            ban.tick();
            economy.tick();
            daily.tick();
            ability.tick();
            spawners.tick();
            ranking.tick();
        }, 20L, 20L);
    }

    /** 이름 변경권으로 바꾼 이름 (없으면 마크 닉네임) */
    static String name(org.bukkit.entity.Player p) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(p.displayName());
    }

    static void msg(CommandSender to, String text, NamedTextColor color) {
        to.sendMessage(Component.text(text, color));
    }
}
