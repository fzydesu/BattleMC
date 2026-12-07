execute store result score #round mcb_lobby run mcmap round phase
execute if score #round mcb_lobby matches 1 run tellraw @s {"nbt":"lobby_round_active","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute if score #round mcb_lobby matches 1 run return 0
execute unless entity @s[type=minecraft:player] run return 0
execute if entity @s[team=mcb_green] run tellraw @s {"nbt":"team_already_green","storage":"mcmap:messages","interpret":true,"color":"green"}
execute if entity @s[team=mcb_green] run return 0
team join mcb_green @s
execute if entity @s[team=mcb_green] run tellraw @s {"nbt":"team_joined_green","storage":"mcmap:messages","interpret":true,"color":"green"}
