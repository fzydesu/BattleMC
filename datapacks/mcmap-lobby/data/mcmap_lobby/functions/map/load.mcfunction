execute store result score #round mcb_lobby run mcmap round phase
execute if score #round mcb_lobby matches 1 run tellraw @s {"nbt":"lobby_round_active","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute if score #round mcb_lobby matches 1 run return 0
execute if score #loading mcb_lobby matches 1.. run tellraw @s {"nbt":"lobby_loading","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute if score #loading mcb_lobby matches 1.. run return 0
execute in minecraft:overworld store result score #phase mcb_lobby run mcmap terrain phase
execute unless score #phase mcb_lobby matches 1..4 run tellraw @s {"nbt":"lobby_bad_phase","storage":"mcmap:messages","interpret":true,"color":"red"}
execute unless score #phase mcb_lobby matches 1..4 run return 0
scoreboard players set #loading mcb_lobby 1
scoreboard players set #prepared mcb_lobby 0
tellraw @s {"nbt":"lobby_preparing","storage":"mcmap:messages","interpret":true,"color":"yellow"}
function mcmap_b:round/stop
function mcmap_b:internal/clear_xray
execute in minecraft:overworld if score #phase mcb_lobby matches 2..4 run mcmap terrain reset
function mcmap_lobby:map/poll
