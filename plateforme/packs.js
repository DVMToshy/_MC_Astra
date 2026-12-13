// Packs de contenu prêts à importer dans la plateforme (bouton « Packs »).
// Les images sont téléchargées au moment de l'import, puis publiées avec le reste.
window.PANDORA_PACKS = [
 {
  "id": "nourriture",
  "name": "Nourriture de base",
  "description": "30 ingrédients et 20 plats cuisinés, images de la galerie Overflow5M (catégorie food).",
  "folders": [
   {
    "id": "ingredients",
    "name": "Ingrédients",
    "type": "food"
   },
   {
    "id": "plats",
    "name": "Plats",
    "type": "food"
   }
  ],
  "items": [
   {
    "id": "tomate",
    "name": "Tomate",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 3,
     "saturation": 0.3
    },
    "url": "https://item-images.overflow5m.com/images/b4f10765-f6b7-41c8-afc8-9952eb15d41c.png",
    "description": "Bien rouge et juteuse."
   },
   {
    "id": "pomme_de_terre",
    "name": "Pomme de terre",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 1,
     "saturation": 0.3
    },
    "url": "https://item-images.overflow5m.com/images/af35b996-d454-4803-ae98-232950b11713.png",
    "description": "Meilleure une fois cuite."
   },
   {
    "id": "laitue",
    "name": "Laitue",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 2,
     "saturation": 0.3
    },
    "url": "https://item-images.overflow5m.com/images/23f7b7cc-fb01-43e7-8b72-533239bd387f.png",
    "description": "Fraîche et croquante."
   },
   {
    "id": "concombre",
    "name": "Concombre",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 2,
     "saturation": 0.3
    },
    "url": "https://item-images.overflow5m.com/images/5457faaa-256c-47b2-bb67-3da239de39bd.png"
   },
   {
    "id": "champignon",
    "name": "Champignon",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 1,
     "saturation": 0.3
    },
    "url": "https://item-images.overflow5m.com/images/6be09af8-80e9-4d2e-8770-eea6b664cf31.png"
   },
   {
    "id": "epi_de_mais",
    "name": "Épi de maïs",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 3,
     "saturation": 0.4
    },
    "url": "https://item-images.overflow5m.com/images/74bc19dc-5020-461f-819e-7da170fc1b32.png"
   },
   {
    "id": "ble",
    "name": "Blé",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 1,
     "saturation": 0.1
    },
    "url": "https://item-images.overflow5m.com/images/2e89f3d1-3db5-41bf-b920-fa1c0b5ac0de.png",
    "description": "Ingrédient de base de la farine."
   },
   {
    "id": "farine",
    "name": "Farine",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 1,
     "saturation": 0.1
    },
    "url": "https://item-images.overflow5m.com/images/1deddbdb-b0b2-4aac-9009-3fc0d8ed60de.png",
    "description": "Pour le pain, les pâtes et les gâteaux."
   },
   {
    "id": "sucre",
    "name": "Sucre",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 1,
     "saturation": 0.1,
     "fast": true,
     "effects": [
      {
       "effect": "minecraft:speed",
       "level": 1,
       "duration": 5,
       "chance": 100
      }
     ]
    },
    "url": "https://item-images.overflow5m.com/images/9543e695-d0d2-49db-9424-1b7c2ea0c207.png"
   },
   {
    "id": "oeuf",
    "name": "Œuf",
    "folder": "ingredients",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 1,
     "saturation": 0.2
    },
    "url": "https://item-images.overflow5m.com/images/4cadc5c3-6d40-4197-ae0e-7496354d2862.png"
   },
   {
    "id": "beurre",
    "name": "Beurre",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 2,
     "saturation": 0.2
    },
    "url": "https://item-images.overflow5m.com/images/be76ab61-ed13-4080-8c49-87cfe26ef75b.png"
   },
   {
    "id": "fromage",
    "name": "Fromage",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 3,
     "saturation": 0.5
    },
    "url": "https://item-images.overflow5m.com/images/5d2ae7bf-bf69-42b7-ba97-3f73629869af.png"
   },
   {
    "id": "lait",
    "name": "Lait",
    "folder": "ingredients",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 2,
     "saturation": 0.3,
     "drink": true
    },
    "url": "https://item-images.overflow5m.com/images/a67b1d06-ce26-4f66-b5a5-b1aaca29482f.png"
   },
   {
    "id": "pain",
    "name": "Pain",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 5,
     "saturation": 0.6
    },
    "url": "https://item-images.overflow5m.com/images/b3ef835d-565e-4c24-b8ed-1e65907f5f69.png",
    "description": "Tout juste sorti du four."
   },
   {
    "id": "pates",
    "name": "Pâtes",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 1,
     "saturation": 0.1
    },
    "url": "https://item-images.overflow5m.com/images/d7b6de4a-ca7a-48b5-8082-bd2ff6f22922.png",
    "description": "À cuire avant de manger."
   },
   {
    "id": "nouilles",
    "name": "Nouilles",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 1,
     "saturation": 0.1
    },
    "url": "https://item-images.overflow5m.com/images/e0afa1af-e878-4f77-99f4-b2944811d129.png",
    "description": "À cuire avant de manger."
   },
   {
    "id": "boeuf_cru",
    "name": "Bœuf cru",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 3,
     "saturation": 0.3
    },
    "url": "https://item-images.overflow5m.com/images/ed6cb22a-98e0-4c32-8a39-4530c2dbb5a0.png",
    "description": "À cuire avant de manger."
   },
   {
    "id": "poulet_cru",
    "name": "Poulet cru",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 2,
     "saturation": 0.3,
     "effects": [
      {
       "effect": "minecraft:hunger",
       "level": 1,
       "duration": 30,
       "chance": 30
      }
     ]
    },
    "url": "https://item-images.overflow5m.com/images/358bdc48-a775-44d5-ad51-829fd9c3c979.png",
    "description": "À cuire avant de manger."
   },
   {
    "id": "cotelette_de_porc_crue",
    "name": "Côtelette de porc crue",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 3,
     "saturation": 0.3
    },
    "url": "https://item-images.overflow5m.com/images/45159b12-9640-4741-b271-20737327f41b.png",
    "description": "À cuire avant de manger."
   },
   {
    "id": "filet_de_poisson",
    "name": "Filet de poisson",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 2,
     "saturation": 0.1
    },
    "url": "https://item-images.overflow5m.com/images/df8c6661-7aa1-463d-a643-aa1b5aa261fb.png",
    "description": "À cuire avant de manger."
   },
   {
    "id": "jambon",
    "name": "Jambon",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 4,
     "saturation": 0.5
    },
    "url": "https://item-images.overflow5m.com/images/83ffc404-1234-495d-b35c-05a24bc23ee0.png"
   },
   {
    "id": "bacon",
    "name": "Bacon",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 2,
     "saturation": 0.3
    },
    "url": "https://item-images.overflow5m.com/images/cc2c1d12-d51b-4357-ae67-bb7d4aedc53e.png"
   },
   {
    "id": "pomme",
    "name": "Pomme",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 4,
     "saturation": 0.3
    },
    "url": "https://item-images.overflow5m.com/images/1453579c-b023-45b5-ac00-c32db6b757bc.png"
   },
   {
    "id": "banane",
    "name": "Banane",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 4,
     "saturation": 0.3
    },
    "url": "https://item-images.overflow5m.com/images/f7af1ddf-5470-44d8-9990-5ea9b56a3274.png"
   },
   {
    "id": "orange",
    "name": "Orange",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 4,
     "saturation": 0.3
    },
    "url": "https://item-images.overflow5m.com/images/5b73f559-f917-4a92-ba5e-259b95fb5d18.png"
   },
   {
    "id": "citron",
    "name": "Citron",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 1,
     "saturation": 0.1
    },
    "url": "https://item-images.overflow5m.com/images/e8d82750-e8d1-45ac-a3b7-87bd0f7c8b44.png",
    "description": "Très acide."
   },
   {
    "id": "fraise",
    "name": "Fraise",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 2,
     "saturation": 0.2,
     "fast": true
    },
    "url": "https://item-images.overflow5m.com/images/c81bcb5c-ce1b-4ec1-8c43-39ef83d06a97.png"
   },
   {
    "id": "raisin",
    "name": "Raisin",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 2,
     "saturation": 0.2,
     "fast": true
    },
    "url": "https://item-images.overflow5m.com/images/72c2274d-061d-4985-9c4a-8a9cb1ca4953.png"
   },
   {
    "id": "miel",
    "name": "Miel",
    "folder": "ingredients",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 6,
     "saturation": 0.1,
     "drink": true
    },
    "url": "https://item-images.overflow5m.com/images/760101f7-1c63-4f4d-a698-e80c2e765712.png"
   },
   {
    "id": "olives",
    "name": "Olives",
    "folder": "ingredients",
    "type": "food",
    "stack": 64,
    "food": {
     "nutrition": 2,
     "saturation": 0.2,
     "fast": true
    },
    "url": "https://item-images.overflow5m.com/images/8393398d-3dbe-4f85-85c4-751d85518f2a.png"
   },
   {
    "id": "spaghetti_boulettes",
    "name": "Spaghetti aux boulettes",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 10,
     "saturation": 0.8
    },
    "url": "https://item-images.overflow5m.com/images/4054841f-061e-49b4-99f6-488627a90ea2.png"
   },
   {
    "id": "lasagnes",
    "name": "Lasagnes",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 12,
     "saturation": 0.9
    },
    "url": "https://item-images.overflow5m.com/images/ecdc6b37-7bb9-46b2-ae6d-9c788f303a38.png"
   },
   {
    "id": "pizza_margherita",
    "name": "Pizza margherita",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 10,
     "saturation": 0.7
    },
    "url": "https://item-images.overflow5m.com/images/d23c9015-4853-4da9-b45f-e7aa900a7914.png"
   },
   {
    "id": "burger",
    "name": "Burger",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 10,
     "saturation": 0.8
    },
    "url": "https://item-images.overflow5m.com/images/07d8a9df-4b0c-4f10-8886-82391073b067.png"
   },
   {
    "id": "hot_dog",
    "name": "Hot-dog",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 8,
     "saturation": 0.6,
     "fast": true
    },
    "url": "https://item-images.overflow5m.com/images/ce3cf980-afe1-4b46-83de-aa75772aeea4.png"
   },
   {
    "id": "burrito",
    "name": "Burrito",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 9,
     "saturation": 0.7
    },
    "url": "https://item-images.overflow5m.com/images/dbf2efc0-82b5-47ba-852e-50867b6455e4.png"
   },
   {
    "id": "taco_au_boeuf",
    "name": "Taco au bœuf",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 7,
     "saturation": 0.6,
     "fast": true
    },
    "url": "https://item-images.overflow5m.com/images/08fa2b4c-1c85-4d82-b09c-59fe86a41ce2.png"
   },
   {
    "id": "ramen",
    "name": "Ramen",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 9,
     "saturation": 0.7,
     "effects": [
      {
       "effect": "minecraft:regeneration",
       "level": 1,
       "duration": 8,
       "chance": 100
      }
     ]
    },
    "url": "https://item-images.overflow5m.com/images/cf2accd7-6a6e-4a60-b88e-604d1a9b7037.png",
    "description": "Un bol bien chaud."
   },
   {
    "id": "pad_thai",
    "name": "Pad thaï",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 9,
     "saturation": 0.7
    },
    "url": "https://item-images.overflow5m.com/images/aa778bb1-a9b8-4634-a392-3773e85d0685.png"
   },
   {
    "id": "mac_and_cheese",
    "name": "Mac and cheese",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 8,
     "saturation": 0.7
    },
    "url": "https://item-images.overflow5m.com/images/5c7732f3-3195-45ea-ae14-2ae690e7504a.png"
   },
   {
    "id": "soupe_de_tomate",
    "name": "Soupe de tomate",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 6,
     "saturation": 0.6,
     "effects": [
      {
       "effect": "minecraft:regeneration",
       "level": 1,
       "duration": 5,
       "chance": 100
      }
     ]
    },
    "url": "https://item-images.overflow5m.com/images/9d15372c-8346-4438-8e4a-820e2d11cffa.png"
   },
   {
    "id": "ragout_de_viande",
    "name": "Ragoût de viande",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 12,
     "saturation": 1.0,
     "effects": [
      {
       "effect": "minecraft:resistance",
       "level": 1,
       "duration": 30,
       "chance": 100
      }
     ]
    },
    "url": "https://item-images.overflow5m.com/images/0edfc237-841c-4740-8c97-80b482506533.png",
    "description": "Tient au corps."
   },
   {
    "id": "paella",
    "name": "Paella",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 12,
     "saturation": 0.9
    },
    "url": "https://item-images.overflow5m.com/images/7f51cf5b-85da-4a94-8ca9-8732b12ccb3d.png"
   },
   {
    "id": "fish_and_chips",
    "name": "Fish and chips",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 10,
     "saturation": 0.7
    },
    "url": "https://item-images.overflow5m.com/images/4b8d3ae9-1e49-4260-98e1-1a7bfed7cbf7.png"
   },
   {
    "id": "salade_de_poulet",
    "name": "Salade de poulet",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 6,
     "saturation": 0.8,
     "effects": [
      {
       "effect": "minecraft:absorption",
       "level": 1,
       "duration": 30,
       "chance": 100
      }
     ]
    },
    "url": "https://item-images.overflow5m.com/images/0efb8842-8e30-4478-9c02-cb8b0f2d9288.png"
   },
   {
    "id": "sandwich_au_jambon",
    "name": "Sandwich au jambon",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 7,
     "saturation": 0.6,
     "fast": true
    },
    "url": "https://item-images.overflow5m.com/images/36617ad0-c10b-4774-892f-e389d936b9ad.png"
   },
   {
    "id": "pancakes",
    "name": "Pancakes",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 6,
     "saturation": 0.6,
     "effects": [
      {
       "effect": "minecraft:speed",
       "level": 1,
       "duration": 20,
       "chance": 100
      }
     ]
    },
    "url": "https://item-images.overflow5m.com/images/f2c09f4d-5180-454e-a996-eec5f1b3cd93.png"
   },
   {
    "id": "hachis_parmentier",
    "name": "Hachis parmentier",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 12,
     "saturation": 0.9
    },
    "url": "https://item-images.overflow5m.com/images/28477156-8642-469c-b9a2-ef6059c3ef3e.png"
   },
   {
    "id": "steak_pommes_de_terre",
    "name": "Steak pommes de terre",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 14,
     "saturation": 1.0,
     "effects": [
      {
       "effect": "minecraft:strength",
       "level": 1,
       "duration": 30,
       "chance": 50
      }
     ]
    },
    "url": "https://item-images.overflow5m.com/images/143508a5-a9e2-45b9-bfae-7b6755b6bca0.png",
    "description": "Le repas du costaud."
   },
   {
    "id": "tarte_aux_myrtilles",
    "name": "Tarte aux myrtilles",
    "folder": "plats",
    "type": "food",
    "stack": 16,
    "food": {
     "nutrition": 8,
     "saturation": 0.5,
     "effects": [
      {
       "effect": "minecraft:speed",
       "level": 1,
       "duration": 15,
       "chance": 100
      }
     ]
    },
    "url": "https://item-images.overflow5m.com/images/53b45112-dad4-42af-9067-15116e90dc91.png"
   }
  ]
 }
];
