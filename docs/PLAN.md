# Build plan

## Goal

Play a full property-trading board game without paper money. A payment should take a few seconds, nobody should need to give change, and every phone should agree on who owns what.

The first real test comes at the end of milestone 3: a family plays a whole evening with the app and never reaches for the paper money.

## Out of scope

The table already does these well, so the app does not track them:

- dice rolls, piece positions and whose turn it is
- turns spent in jail
- shuffling and drawing cards

Voice commands and camera features are also out of scope.

## Glossary

Use these terms in the code and in the app.

| Term | Meaning |
|---|---|
| Host | The phone that runs the game. Its owner is the banker. |
| Banker | The player who approves bank requests. They also play. |
| Payday | The fixed sum collected for passing the start space. |
| Centre pot | Money in the middle, collected by whoever lands on its space. |
| Release card | A card kept to leave jail. It can be used or traded. |
| Set | A colour group of streets. |
| Transport, utility | Properties whose rent depends on how many the owner holds. |
| Board | A data file with names, prices, rents and fees. |

## Technical design

### Shape

```
Host phone (Android)
├── Rules engine     Kotlin, no Android code
├── Game server      HTTP and WebSocket on the local network
├── Event log        saved on the phone
└── Player screens   the web client in a WebView

Every guest          a browser or the app, loading the web client from the host
```

iPhone players need a web page, so the player screens are built once as a web client and used everywhere. Only the host has to install the app. Kotlin covers hosting, saving and permissions.

### Parts

| Part | Choice | Reason |
|---|---|---|
| `engine/` | Plain Kotlin module | The rules run in fast tests without a phone |
| `server/` | Ktor with the CIO engine | Serves the web client and WebSockets from one Kotlin process |
| `app/` | Android, Kotlin | Hosting, finding nearby games, storage and permissions |
| `web/` | TypeScript, Preact, Vite | Small download for guests, and one set of screens |
| `boards/` | JSON files with a schema | Boards can be swapped without touching code |

Pin exact versions in milestone 0. Test Ktor CIO on a real phone in that milestone, before anything depends on it.

### Game state

- Clients send **commands**, such as "pay 50 to the centre pot". The host checks each one and records **events**. Only the host changes the game.
- The state is always the result of replaying the event log. This gives saving, undo, statistics and host backup from one mechanism.
- Every command has a unique id. If a phone sends the same one twice after a dropped connection, the host applies it once.
- Money is a whole number. Each event states who paid, who received and how much, and a test checks that no money appears or disappears.
- After a reconnect, a client gets a fresh snapshot, then live events.
- Each takeover raises the takeover number. A host that finds the same game elsewhere with a higher number stops and joins it. If two phones take over at once, a random value decides which one gives way.

### Privacy and trust

- Each phone makes up a secret and keeps it. The host remembers which players belong to which secret, so a phone gets its players back after a lost connection.
- The host checks this on every command, so one phone cannot act for another phone's players.
- If a phone breaks or forgets its secret, the host can let another phone take over that player.
- The host chooses which phones keep a copy of the game. A copy holds every balance and the secrets of all phones, because the players must still get their seats back after a takeover.
- When another phone takes over, each page moves to it and brings its secret along in the part of the address that browsers never send.
- If balances are private, the host leaves the amounts out of the data it sends. Hiding them only on screen would not be enough.
- Local traffic is plain HTTP, so someone on the same wifi could read it. The app stores no real money, passwords or personal details beyond the names players type.

### Android constraints

- The app targets Android 16 (API 36) for now. Apps that target Android 17 (API 37) must ask for the `ACCESS_LOCAL_NETWORK` permission before using the local network. Explain why before asking, and show a way forward if it is refused.
- Hosting needs a foreground service so the game survives the screen turning off. The `connectedDevice` type fits, and needs its own permission from Android 14.
- Some guest wifi networks stop phones from reaching each other. Detect this and suggest a phone hotspot.
- Safari may sleep during a game. Reconnecting has to be quick and automatic.

## Rules

### Who approves what

| Action | Approved by |
|---|---|
| Payday, buying, building, selling, mortgages, bank payouts, centre pot, keeping a release card, starting an auction | Banker |
| Rent bill, or a request for money | The player paying |
| Trade | The other player |
| Rent you pay yourself, taxes, gifts | Nobody |
| Undo | Every player whose money or property would change, and the banker if the bank or centre pot was involved |

The banker's own requests go straight through and appear in the shared log. A game can also use an automatic bank, where requests are approved at once and everyone is notified.

### Money

- Pay or collect the same amount from several people at once.
- Taxes and card fees go to the centre pot or the bank, depending on the game's settings.
- Repair bills are worked out from the buildings a player owns.

### Property

- Rent always comes from the board data and what is actually built. Players cannot pick another level.
- Streets charge a base rent, a higher rent for a full set, and then a rent per building level.
- A player can move a whole set to any building level in one request.
- The bank has a limited number of houses and hotels.
- Card rent covers cards that send a player to a transport or utility space at a special rate.
- Mortgaged property earns no rent.
- Breaking a building rule shows a warning that the player can override. The banker sees the same warning.

### Auctions

- 20 seconds on the clock. A bid in the last 10 seconds puts it back to 10.
- Quick bids of 1, 5, 10, 20, 50, 100 and 500, plus a typed amount.
- The host's clock decides. Nobody can bid more than they have.
- The winner pays at once. With no bids, the bank keeps the property.
- The highest bid is set aside, so its bidder cannot spend that money until the auction ends.
- If the host restarts, a running auction gets a fresh 20 seconds.

### Undo

- An undo puts back everything that happened at the same time, such as both sides of a trade.
- It is refused if something later depends on it: the money is spent, or the property has been sold, built on or mortgaged.
- Bankruptcy cannot be undone.

### Bankruptcy

- When a player cannot pay, the app shows what they could raise by selling and mortgaging.
- If that is not enough, they can declare bankruptcy.
- Owed to a player: cash, properties, buildings and release cards all go to that player.
- Owed to the bank or centre pot: cash goes to the bank, buildings are removed, and the properties are auctioned one at a time.
- The banker can keep running the bank after going out.

## Milestones

Each milestone ends with something that can be used or tested. Do not start the next until its checks pass.

### 0. Foundations

- [x] Gradle project with the modules above, and the web client building into the app
- [ ] Continuous integration: engine tests, web tests, a debug build, and hosting on an emulated phone
- [x] Board schema and one original board
- [ ] Trial: a phone hosts a page that a second Android phone and an iPhone can open
- [ ] Install by QR code, from a signed release on GitHub

**Done when** all three phones show the same live counter, and it recovers after wifi is turned off and on.

### 1. Rules engine

- [x] Commands, events and replay
- [x] Money, property, rent, building, mortgages and bankruptcy
- [x] Randomised tests that play thousands of games and check that money always balances

**Done when** every rule above, apart from auctions, trades and undo, has a passing test and a refused-action test.

### 2. Joining and money

- [x] Create a game: names, starting cash, bank type, private balances, centre pot
- [x] Join by scanning the host's QR code, or from the list of nearby games in the app
- [x] Several players on one phone, with a clear way to switch
- [x] Account screen, payments, requests and the centre pot
- [x] Bank tab: approvals for the banker, a view-only log for everyone else

**Done when** four players on three phones can make 50 payments, including through a lost connection, and every balance matches.

### 3. Property and rent: first playable version

- [x] Buy by colour set
- [x] Rent in both directions, with bills to approve
- [x] Double-payment guard: if a bill and a payment for the same visit cross, ask before taking both
- [x] Portfolio, building, selling and mortgages
- [x] Repairs, card rent and release cards
- [x] Raising money, bankruptcy and the winner screen
- [x] Save after every event, and resume a game later

**Done when** a full game is played at a real table without paper money.

### 4. Auctions, trades and undo

- [x] Live auctions, including the queue after a bankruptcy
- [x] Trades with counter-offers
- [x] Undo with consent, refused when later events depend on the one being undone

**Done when** bids placed at the same moment on different phones always produce one agreed winner.

### 5. When things go wrong

- [x] A second Android phone keeps a copy of the event log and can take over as host
- [x] A takeover number, so an old host coming back cannot split the game
- [x] Hand the banker role to someone else
- [x] A player leaves early: their property is auctioned or returned to the bank, as the table chooses
- [x] End at an agreed time, with the highest net worth winning

**Done when** the host phone is switched off mid-game and play continues with nothing lost.

### 6. Boards, statistics and release

- [x] Board editor, with import and export
- [x] Net worth over time, best-earning property and final rankings
- [x] Accessibility pass: large text, screen readers, and no meaning carried by colour alone

**Done when** someone outside the project can install the app, enter their own board and finish a game.

## Risks

| Risk | Response |
|---|---|
| The server does not run well on a phone | Proved or replaced in milestone 0 |
| Android stops the host in the background | Foreground service, tested with the screen off for an hour |
| Wifi blocks phones from reaching each other | Early check and a hotspot suggestion |
| Entering a payment is slower than handing over notes | Time it with real players in milestone 2 |
| Branding from a commercial game slips in | Naming rule, original board, and a check before each release |

The word list for that last check is kept outside the repository, so the names never appear in it.

## Open decisions

- Whether the automatic bank should limit how often a player can collect payday
- Whether sending a rent bill should take one tap fewer, by sending as soon as the player is chosen
- Whether the new owner pays a fee when mortgaged property changes hands
