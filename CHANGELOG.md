# Changelog

## 2.1.0

- **Much smaller factories.** Each machine now hands its work straight to the next one, with no storage in the middle, and the steps of a side branch sit on top of the machine that uses them. Over 1,595 items, compact lines take less than half the blocks (158 to 70 on average) and lines with normal belts less than a third (324 to 90). A one-step line went from about 69 blocks to 11. It applies to every line by itself; there is nothing to turn on. Lines saved before are drawn with the new layout, so a factory you are still building from the ghost changes shape: finish it from its schematic.
- **Barrels sit beside the machine that uses them,** so in a line with side branches some are higher up, and the same material can go in several. Each sign, and the label of the ghost, says how much goes in each one. The few lines that still work around an item vault (121 of 1,595) keep their row of barrels at the front, and their signs say only the material.
- Loose machines stand closer together and take a third less ground.
- **Fixed: the Schematicannon did not put the slot covers on empty crafters,** so a line with them never started until you added them by hand. Now it places them, and asks for them with the other materials.
- **The ghost factory costs far fewer frames.** Its blocks are prepared once instead of on every frame, and what is out of sight is not drawn.
- **Factories are laid out faster,** and the planner draws with less work.
- Making the ghost fit in the free space takes less time.
- **Fixed: two factories of the same item within 256 blocks stopped each other** through their redstone links, even when one was missing materials. Each saved schematic now has its own signal, so save it again for the second factory. Factories already built keep the old signal: change the frequency of the links in one of them.
- Fixed: a blueprint on the wall was lost when water, an explosion or a piston took it down. It now drops as an item.
- Fixed: a blueprint could be hung on blocks that cannot hold it, such as a torch or a flower.
- Fixed: a blueprint hung where there was a Control Board a moment before kept showing the board.

## 2.0.0

- **Plug and play factories.** A new line starts connected and compact (the old Mini). Every material goes in a row of barrels at the front and belts carry it inside; the result comes out in its own barrel. With normal belts, the line changes to compact by itself when that leaves fewer steps by hand.
- **Signs on the barrels.** The schematic says on each barrel what to put in, where the result comes out and where to pour water or lava, in your language.
- **Far fewer steps by hand.** Compact lines now hold twice the materials between floors, mix up to eight ingredients, also with a liquid, and craft with up to nine different ones. What only another kind of machine can make (AE2's inscriber, a cooking pot, a smithing table) is asked for ready-made with the other materials, and its card says where to make it. So are the liquids another step would make: pour them in, like water. Click the card and pick the recipe if you want its steps drawn.
- **More machines from Create addons:** the fans that freeze and the ones that turn things into their End version (Create: Dragons Plus, Garnished), the slicer of Slice & Dice, the rolling mill of Crafts & Additions and assemblies such as the portable engine of Create Aeronautics.
- **Factories that make their own raw materials.** A cobblestone generator, iron from washed gravel and a tree farm that cuts and replants itself, joined to the line, so you gather less. One button turns them on.
- **Dyed blocks and other special crafting recipes** come out of the factory too: they are made with mechanical crafters.
- **Several products in one factory,** up to 8. Shared parts are made once, with one storage and one engine, and each product has its own barrel. **Whole base** can also turn your saved lines into one factory.
- **Build as a team.** Share your ghost factory on the server: each layer is split among those who join, and you see in each one's color what the others are building.
- **Control Board.** A new wall screen that shows live what each marked factory makes, how many machines work and which one stopped. Boards side by side join into a larger screen.
- **The ghost fits itself.** It shows in red the blocks in the way and how many have no ground under them. Sneak and right-click, and it arranges itself in the free space there is.
- **The ghost factory is the same as the schematic.** Saving the schematic removes an old ghost of that item with another layout.
- **Compact lines start sooner and waste less.** Each step keeps only a few pieces, floors share their materials and mixers take one of each, so a long line gives its first piece in minutes. The drawer reminds you to put in some extra.
- When two mods make different things from the same item in the same machine, Linewright plans with the one the machine really makes.
- A deployer that keeps its tool, such as a honeycomb block, also gets it from the front barrels.
- **Its own creative tab.**
- The box in the corner is sharp at any interface scale.
- Water wheels leave room to pour their water without breaking blocks.
- Compact lines leave an open trapdoor in front of each spot that needs water or lava, so you can pour it with a bucket. Its sign points at it.
- What a line leaves over goes to a barrel of its own, and its sign says what it is.
- The labels of the ghost can be read whole, also with shaders.
- Fixed: steam engines pasted from a schematic did not join their shaft and never started.
- Fixed: one-block-wide crafters at the end of a line had their barrel in the way of a cogwheel, so the whole line lost its compact layout.
- Fixed: a deployer next to a crafter could turn a cogwheel the wrong way and stop the line.
- Fixed: two mechanical arms side by side could jam the gears of a floor.
- Fixed: some recipes of the slicer did not ask for a knife.
- Fixed: lines with many arm trips promised more than they could make.

## 1.9.0

- **Engines made to order.** Write the SU you need, pick the speed and what drives it (water wheels, windmill, steam or, with Create Aeronautics, portable engines) and get the engine as a ghost factory or a schematic, with its list of blocks.
- **Compare types.** The four side by side: size, blocks, coal per hour and materials.
- **They feed themselves.** Steam and portable engines come with the barrel and the arms that hand out the fuel, and steam with its water pump. The drawer says how much coal they burn in an hour.
- **Pick the engine of a line.** The power source of a line can now be any of the four, already joined. Before, it was always water wheels.
- **Expand an engine you have.** Mark it, write how much it must hold in total and get only what is missing.
- **An engine room.** Engines can have a floor, walls and a roof, like the lines.
- With the tube in your hand, the corner says how much stress a marked factory uses and how much it can hold.
- Works with 1.8.0 on the other side. Engines are saved like any other line, but 1.8.0 shows them as a line that makes that part.

## 1.8.0

- **Build it layer by layer.** The ghost factory shows the layer you are on, from the ground up, and what it still needs. Turn it off to see the whole ghost, as before.
- **It marks mistakes.** Red outline for a block that is wrong or turned, yellow for one without its filter, its amount or its frequency. Look at it to read how to fix it. Before, a block facing the wrong way counted as placed.
- **Read a factory.** Mark a factory you already have, let it run until the result comes out, and open it as a line with its recipes and the most it can make.
- **Floor, walls and roof.** Put the line in a building of stone, wood, brick, industrial iron or deepslate, in the ghost factory and in the schematic. Off by default.
- Fixed: with a new tube, before saving any line in it, the corner said nothing about the ghost factory.
- Works with 1.7.0 on the other side. The building is only saved, and factories are only read, when the server has 1.8.0.

## 1.7.0

- **Power source included.** Turn on **Water wheels** in the space of a line with belts, normal or mini, and it comes with the large water wheels it needs, their gears to reach the speed of the line and the spots for the water. Nothing is left to connect.
- **Keep an amount in the barrel.** Write how many you want and the line stops by itself when the barrel of the result has them, and starts again when a quarter is gone.
- **Mini lines do nearly every step by themselves.** A mechanical arm hands out the ingredients of crafting recipes with several materials or gaps, of mixtures of three to six ingredients and of sequenced assembly, and a deployer polishes with sand paper made in the line. Precision mechanisms, electron tubes and brass funnels come out with nothing by hand. Of the 1,476 items of Create and Minecraft with a line, 59 still have a step by hand in Mini; the drawer says which steps.
- In lines with normal belts, the drawer says when the Mini version has nothing by hand, and how many alike make the same amount.
- **Stonecutter recipes on a saw.** Create's saw makes them with a filter, so these steps are now automatic, with their machines counted. If the server turns that off, they stay by hand.
- Fixed: sequenced assembly counted a single deployer or press for all its steps. Each step has its own now, so these lines ask for more machines and SU than before.
- Fixed: joined mechanical crafters placed by a Schematicannon could leave one of them without items, and the line got stuck. This is Create remembering the group before the last crafter is there. With this version on the server it no longer happens; if you have one stuck, leave the area so it unloads and come back, or restart the world.

## 1.6.0

- **Mini lines.** A third choice in the space drawer builds the same automatic line with one machine for each step, stacked in floors around an item vault, and says how much it makes that way. The cogwheel line takes 9 × 7 blocks of ground instead of 22 × 32.
- Set a largest height and the tower uses fewer floors. The map shows each floor.
- Materials that go through the vault stop coming in when there is enough of them, so one that is left over does not fill it.
- Lines with pipes made by a step, or with more than two rows of mechanical crafters in it, use a compact layout with belts instead of the tower.
- Fixed: with belts on, 24 items (for example the Redstone Link) had a cogwheel that turned against a belt, and parts of the line broke when you powered it. If you built one with 1.5.0, save the schematic again.
- Fixed: in very large lines with several fans, a glass block took the place of a shaft and some belts did not move.
- Fixed: saws were counted as if they cut five items at once. Lines that cut a lot now ask for the saws they need. The times of presses and spouts are closer to the game too.
- Fixed: a barrel could say "the result comes out here" when it held a material for a step done by hand.

## 1.5.0

- **Belts and pipes.** A switch in the space drawer joins the machines of a line: belts, funnels, chutes, filters, pipes and pumps, in the ghost factory and in the schematic. Each material travels on its own belt, from the barrels in front to the barrel with the result, and a single shaft moves everything.
- Steps it cannot join yet keep their own barrels, to connect by hand: sequenced assembly, crafting recipes with more than one material or with gaps in their shape, and mixtures of more than two ingredients. It says which ones.
- The ghost factory says what goes in each barrel and which filter each part needs.
- Off by default: the machines-only layout is the same as in 1.4.0.

## 1.4.0

- **Largest size.** Set the width, length and height a line can take. The machines are laid out to fit, on more than one floor if needed, and it says so when they do not.
- **Compact layout.** The ghost factory and the schematic now take less ground: steps that pass items to each other stay close, and the shafts are counted in.
- **View from above.** See the layout, step by step, before you build it.
- A ghost factory placed with an earlier version is laid out again: place it anew if you had not finished building it.

## 1.3.0

- **Upgrade a line.** Says which machines to add to get more out of a line you already built.
- **Compare recipes.** Materials, machines and SU of the whole line with each recipe.
- **Whole base.** Adds up several lines of the tube: materials, machines and power.
- **Schematics.** Saves a line as a Create schematic, with its machines joined by shafts, for the Schematicannon.
- Says on screen when a recipe of another mod cannot be read.

## 1.2.0

- **Machine costs.** A switch in the materials list also asks for the materials of the machines you do not have yet.
- **Power.** Click the SU figure to see how many water wheels, windmills or steam engines move the line.
- **Ghost factory.** Shows the machines of a line in the world, each one in its place, until you build them.
- **Factory watch.** Mark a running factory with the tube to see which machine is the slowest and which ones stopped, and why.
- **Alerts.** A chat message when a machine of a marked factory stops, with the reason. It can be turned off in the mod settings.
- Fixed a stray "%s" in the panel of an item that can also be found in the world.
- Works with 1.0.0 and 1.1.0 on the other side; the factory watch needs 1.2.0 on both.

## 1.1.0

- **Materials list.** Compares the line with what you carry and with the chests, vaults and tanks you mark, and says what is missing.
- **JEI button.** Every recipe has a button that opens the line of its item; the L key works on any item under the cursor.
- **Line codes.** Copy a line as text and paste it on another drawing board, even on another server.
- The drawing no longer starts under the tool buttons.
- Works with 1.0.0 on the other side: a 1.1.0 client can join a 1.0.0 server (without the materials list), and a 1.0.0 client can join a 1.1.0 server.

## 1.0.0

First public release.
