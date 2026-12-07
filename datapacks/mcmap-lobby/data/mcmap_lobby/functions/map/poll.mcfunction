execute unless score #loading mcb_lobby matches 1 run return 0
execute in minecraft:overworld store result score #phase mcb_lobby run mcmap terrain phase
execute if score #phase mcb_lobby matches 3 run schedule function mcmap_lobby:map/poll 5t replace
execute if score #phase mcb_lobby matches 3 run return 0
execute unless score #phase mcb_lobby matches 1 run scoreboard players set #loading mcb_lobby 0
execute unless score #phase mcb_lobby matches 1 in minecraft:overworld positioned 1218 70 807 run tellraw @a[distance=..32] {"nbt":"lobby_reset_incomplete","storage":"mcmap:messages","interpret":true,"color":"red"}
execute unless score #phase mcb_lobby matches 1 run return 0
execute in minecraft:overworld positioned 1218 70 807 run function mcmap_lobby:map/prepare
