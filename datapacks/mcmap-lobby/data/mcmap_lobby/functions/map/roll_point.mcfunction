execute store result score #point_x mcb_lobby run data get entity @s Pos[0] 1
execute store result score #point_z mcb_lobby run data get entity @s Pos[2] 1
execute if score #point_x mcb_lobby >= #min_x mcb_lobby if score #point_x mcb_lobby <= #max_x mcb_lobby if score #point_z mcb_lobby >= #min_z mcb_lobby if score #point_z mcb_lobby <= #max_z mcb_lobby run function mcmap_b:internal/spawn_point
