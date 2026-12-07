function mcmap_b:round/stop
function mcmap_b:internal/clear_xray
scoreboard players set $rolled mcb_test 0
scoreboard players set $spawned mcb_test 0
execute in minecraft:overworld as @e[type=minecraft:marker,tag=mcb_point,distance=0..] at @s run function mcmap_b:internal/spawn_point
execute if score $rolled mcb_test matches 0 run tellraw @s {"nbt":"loot_no_points","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute if score $rolled mcb_test matches 1.. run tellraw @s {"nbt":"loot_roll_result","storage":"mcmap:messages","interpret":true,"color":"green"}
