scoreboard players add $rolled mcb_test 1
summon minecraft:item_display ~ ~0.06 ~ {Tags:["mcb_loot","mcb_main"],CustomName:'{"text":"mcmap:loot"}',width:2.5f,height:1.25f,view_range:0.5f,item_display:"ground",transformation:{translation:[0.0f,0.02f,0.0f],left_rotation:[0.7071068f,0.0f,0.0f,0.7071068f],scale:[0.85f,0.85f,0.85f],right_rotation:[0.0f,0.0f,0.0f,1.0f]}}
execute positioned ~ ~0.06 ~ as @e[type=minecraft:item_display,tag=mcb_main,distance=..0.04,sort=nearest,limit=1] at @s run function mcmap_b:internal/roll_point
