scoreboard players set $preview_ticks mcb_test 0
execute store result score $preview_round_active mcb_test run mcmap round phase
execute if score $preview_round_active mcb_test matches 1 run return 0
execute as @a[tag=mcb_point_preview] at @s if dimension minecraft:overworld at @e[type=minecraft:marker,tag=mcb_point,distance=..128] run function mcmap_b:internal/point_cursor
