execute if score #selected mcb_lobby matches 7.. run mcmap map prepare
execute if score #selected mcb_lobby matches 7.. run return 0
scoreboard players set #opened mcb_lobby 0
execute if score #selected mcb_lobby matches 1 run function mcmap_lobby:arena/a
execute if score #selected mcb_lobby matches 2 run function mcmap_lobby:arena/b
execute if score #selected mcb_lobby matches 3 run function mcmap_lobby:arena/c
execute if score #selected mcb_lobby matches 4 run function mcmap_lobby:arena/d
execute if score #selected mcb_lobby matches 5 run function mcmap_lobby:arena/e
execute if score #selected mcb_lobby matches 6 run function mcmap_lobby:arena/f
execute unless score #opened mcb_lobby matches 1 run tellraw @a[distance=..32] {"nbt":"lobby_open_failed","storage":"mcmap:messages","interpret":true,"color":"red"}
execute unless score #opened mcb_lobby matches 1 run scoreboard players set #loading mcb_lobby 0
execute unless score #opened mcb_lobby matches 1 run return 0
scoreboard players set $rolled mcb_test 0
scoreboard players set $spawned mcb_test 0
scoreboard players set #auto mcb_lobby 0
execute as @e[type=minecraft:marker,tag=mcb_point,distance=0..] at @s run function mcmap_lobby:map/roll_point
execute store result score #scan mcb_lobby run mcmap loot scan
execute unless score #scan mcb_lobby matches 1 run tellraw @a[distance=..32] {"nbt":"lobby_scan_failed","storage":"mcmap:messages","interpret":true,"color":"red"}
execute unless score #scan mcb_lobby matches 1 run scoreboard players set #loading mcb_lobby 0
execute unless score #scan mcb_lobby matches 1 run return 0
scoreboard players set #loading mcb_lobby 2
tellraw @a[distance=..32] {"nbt":"lobby_scan_running","storage":"mcmap:messages","interpret":true,"color":"yellow"}
schedule function mcmap_lobby:map/finish_load 5t replace
