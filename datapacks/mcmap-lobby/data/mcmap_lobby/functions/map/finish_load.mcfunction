execute unless score #loading mcb_lobby matches 2 run return 0
execute in minecraft:overworld store result score #scan mcb_lobby run mcmap loot phase
execute if score #scan mcb_lobby matches 2 run schedule function mcmap_lobby:map/finish_load 5t replace
execute if score #scan mcb_lobby matches 2 run return 0
scoreboard players set #loading mcb_lobby 0
execute unless score #scan mcb_lobby matches 3 in minecraft:overworld positioned 1218 70 807 run tellraw @a[distance=..32] {"nbt":"lobby_scan_incomplete","storage":"mcmap:messages","interpret":true,"color":"red"}
execute unless score #scan mcb_lobby matches 3 run return 0
scoreboard players operation #prepared mcb_lobby = #selected mcb_lobby
execute in minecraft:overworld positioned 1218 70 807 run tellraw @a[distance=..32] {"nbt":"lobby_load_done","storage":"mcmap:messages","interpret":true,"color":"green"}
