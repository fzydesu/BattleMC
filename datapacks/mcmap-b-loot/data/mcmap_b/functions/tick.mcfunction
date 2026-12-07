execute as @a[tag=mcb_point_editor,scores={mcb_place_click=1..}] if data entity @s SelectedItem{id:"minecraft:warped_fungus_on_a_stick",tag:{McbPointTool:1b}} at @s run function mcmap_b:point/add
scoreboard players reset @a[scores={mcb_place_click=1..}] mcb_place_click
execute if entity @a[tag=mcb_point_preview] run scoreboard players add $preview_ticks mcb_test 1
execute if score $preview_ticks mcb_test matches 6.. run function mcmap_b:internal/preview_points
