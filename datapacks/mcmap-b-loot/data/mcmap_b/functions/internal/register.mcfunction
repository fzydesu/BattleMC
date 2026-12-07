execute if entity @e[type=minecraft:marker,tag=mcb_point,distance=..0.99] run tellraw @s {"nbt":"point_duplicate","storage":"mcmap:messages","interpret":true,"color":"yellow"}
execute if entity @e[type=minecraft:marker,tag=mcb_point,distance=..0.99] run return 0
execute store success score $already mcb_test run forceload query ~ ~
scoreboard players set $added mcb_test 0
execute if score $already mcb_test matches 0 store success score $added mcb_test run forceload add ~ ~
execute if score $added mcb_test matches 1 run summon minecraft:marker ~ ~ ~ {Tags:["mcb_chunk"]}
execute unless score $already mcb_test matches 1 unless score $added mcb_test matches 1 run tellraw @s {"nbt":"point_chunk_failed","storage":"mcmap:messages","interpret":true,"color":"red"}
execute unless score $already mcb_test matches 1 unless score $added mcb_test matches 1 run return 0
summon minecraft:marker ~ ~ ~ {Tags:["mcb_point"]}
execute if score $xray mcb_test matches 1 run function mcmap_b:internal/show_xray_point
tellraw @s {"nbt":"point_registered","storage":"mcmap:messages","interpret":true,"color":"green"}
