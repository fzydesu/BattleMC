execute store result score #round mcb_lobby run mcmap round phase
execute if score #round mcb_lobby matches 1 run tellraw @s {"nbt":"lobby_round_active","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute if score #round mcb_lobby matches 1 run return 0
execute unless entity @s[type=minecraft:player] run return 0
execute if entity @s[team=mcb_red] run tellraw @s {"nbt":"team_already_red","storage":"mcmap:messages","interpret":true,"color":"red"}
execute if entity @s[team=mcb_red] run return 0
team join mcb_red @s
execute if entity @s[team=mcb_red] run tellraw @s {"nbt":"team_joined_red","storage":"mcmap:messages","interpret":true,"color":"red"}
