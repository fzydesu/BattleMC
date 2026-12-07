execute store result score $loot_result mcb_test run mcmap loot roll
execute if score $loot_result mcb_test matches 2 run function mcmap_b:internal/show_bundle
execute if score $loot_result mcb_test matches 1 run function mcmap_b:internal/show_single
execute unless entity @e[type=minecraft:interaction,tag=mcb_pickup,distance=..0.02,sort=nearest,limit=1] run kill @s
