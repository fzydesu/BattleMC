function mcmap_b:round/stop
function mcmap_b:internal/clear_xray
execute in minecraft:overworld run kill @e[type=minecraft:marker,tag=mcb_point,distance=0..]
execute in minecraft:overworld as @e[type=minecraft:marker,tag=mcb_chunk,distance=0..] at @s run function mcmap_b:internal/release_chunk
tellraw @s {"nbt":"point_clear","storage":"mcmap:messages","interpret":true,"color":"green"}
