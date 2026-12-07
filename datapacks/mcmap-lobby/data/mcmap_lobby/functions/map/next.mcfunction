execute store result score #round mcb_lobby run mcmap round phase
execute if score #round mcb_lobby matches 1 run tellraw @s {"nbt":"lobby_round_active","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute if score #round mcb_lobby matches 1 run return 0
execute if score #loading mcb_lobby matches 1.. run tellraw @s {"nbt":"lobby_loading_wait","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute if score #loading mcb_lobby matches 1.. run return 0
scoreboard players add #selected mcb_lobby 1
execute unless score #selected mcb_lobby matches 1..6 run scoreboard players set #selected mcb_lobby 1
execute in minecraft:overworld run function mcmap_lobby:map/show
