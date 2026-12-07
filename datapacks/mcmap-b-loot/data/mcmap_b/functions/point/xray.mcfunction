function mcmap_b:internal/clear_xray
scoreboard players set $xray mcb_test 1
execute in minecraft:overworld as @e[type=minecraft:marker,tag=mcb_point,distance=0..] at @s run function mcmap_b:internal/show_xray_point
tellraw @s {"nbt":"point_xray_on","storage":"mcmap:messages","interpret":true,"color":"aqua"}
