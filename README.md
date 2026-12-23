# Tabletop Banker

An Android app that replaces the paper money in property-trading board games. You keep the board, dice and pieces. The app handles the cash, the property records and the sums.

**Status: early development.** You can play a full game: buying, rent, building, auctions, trades, undo and saved games all work. So do your own boards, and another phone taking over if the host is lost. The [build plan](docs/PLAN.md) lists what is still to be tested.

## Install

Only the host needs the app. Everyone else can join in their browser, on Android or iPhone.

Scan this with the Android phone that will host, then open the file it downloads. Android will ask you to allow installs from your browser.

<img src="docs/install-qr.png" width="200" alt="QR code that downloads the newest version of the app">

You can also get it from the [releases page](https://github.com/infinitejest69/tabletop-banker/releases/latest). The code and link start working when the first version is released. The app has a **Share the app** button that shows the same code.

## What it will do

- **Accounts:** a balance and a statement for each player, like a banking app.
- **Rent:** the owner sends a bill, or the player who landed pays it. The app works out the amount.
- **Property:** buy from the bank, build on a whole set at once, mortgage and sell.
- **Auctions:** everyone bids from their own phone against a countdown.
- **Trades:** offer any mix of cash, properties and cards.
- **Bank:** one player is the banker and approves requests. Everyone can see the log.
- **The rest:** a centre pot, group payments, repair bills, bankruptcy, undo, and saved games.
- **Endings:** play to the last player or to a time limit, then see the final positions, everyone's worth over time and the best properties.

## How it works

One Android phone hosts the game over your wifi. Other players scan a code on the host's screen and play in their browser, or tap **Join a game** in the app to find it. There are no accounts, and your game stays on your own network.

The app keeps the screen on during a game. Untick **Keep screen on** to save battery. Phones that play in a browser follow their own screen setting.

### If the host's phone is lost

The host can tick **Backup phone** next to any player who joined with the app. That phone then keeps a copy of the game. If the host's phone breaks, runs out of battery or leaves, the backup phone offers to take over, and the other players move to it by themselves. If the old host comes back, it joins the new one instead of running the game twice.

The copy holds everything the host knows, including private balances, so only the host can choose who keeps it.

## Boards

The app comes with an original board. Before a game, the host can tap **Make your own board** and enter the names, prices and rents of a board they own. Boards you enter stay on your devices. To move one to another phone, tap **Share** to show its code. On the other phone, tap **Scan a board**. You can also send a board as text.

## Build it yourself

You need JDK 17 or later, Node 24 or later, and the Android SDK with `ANDROID_HOME` set.

```bash
./gradlew :app:assembleDebug
```

To try it on a computer without a phone, build the web client and start the host, then open the two addresses it prints. The first is the host's screen, and the second is for a guest:

```bash
(cd web && npm ci && npm run build) && ./gradlew :server:devServer
```

## Contributing

Ideas and bug reports are welcome in the issues. Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request, especially the naming rule.

## Licence

[MIT](LICENSE). This is an independent project. It is not affiliated with or endorsed by any board game publisher.
