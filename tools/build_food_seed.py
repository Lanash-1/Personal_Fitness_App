#!/usr/bin/env python3
"""Builds app/src/main/assets/seed/foods.json, the food list shipped with the app.

Usage:
    python3 -I tools/build_food_seed.py <folder with the USDA SR Legacy CSV files>

The folder is the unpacked "SR Legacy" download from https://fdc.nal.usda.gov/download-datasets
(food.csv and food_nutrient.csv are read). That data is in the public domain (CC0).

How the numbers are made
------------------------
Every dish below is a recipe: raw ingredients in grams, and what the finished dish weighs.
Ingredient values come from the USDA table, so each number can be traced and corrected. The
recipes are ordinary home or restaurant ones and the results are estimates: a restaurant that
is generous with oil will be well above them. Foods marked est=True (restaurant, bakery and
packaged food) vary the most.

A few ingredients are not in the USDA table (see APPROX); their values are rounded figures of
the kind printed on packets.

When this file changes, raise SEED_VERSION, and CURRENT_SEED_VERSION in FoodRepository.kt to
match: that is what makes installed copies of the app reload the list.
"""

import csv
import json
import os
import sys

SEED_VERSION = 2

OUTPUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "assets", "seed", "foods.json")

# Ingredient -> description in the USDA table (exact, or a prefix that matches one food only).
USDA = {
    # Grains and flours
    "rice": "Rice, white, long-grain, regular, raw, unenriched",
    "rice_parboiled": "Rice, white, long-grain, parboiled, unenriched, dry",
    "rice_brown": "Rice, brown, long-grain, raw",
    "rice_flour": "Rice flour, white, unenriched",
    "rice_puffed": "Cereals ready-to-eat, rice, puffed, fortified",
    "atta": "Wheat flour, whole-grain (Includes",
    "maida": "Wheat flour, white, all-purpose, unenriched",
    "rava": "Semolina, unenriched",
    "besan": "Chickpea flour (besan)",
    "cornflour": "Cornstarch",
    "millet": "Millet, raw",
    "oats": "Cereals, oats, regular and quick, not fortified, dry",
    "cornflakes": "Cereals ready-to-eat, RALSTON Corn Flakes",
    "pasta": "Pasta, dry, unenriched",
    "noodles": "Noodles, egg, dry, unenriched",
    "instant_noodles": "Soup, ramen noodle, any flavor, dry",
    "bread": "Bread, white, commercially prepared (includes soft bread crumbs)",
    "bread_brown": "Bread, whole-wheat, commercially prepared",
    "bun": "Rolls, hamburger or hotdog, plain",
    # Pulses
    "urad": "Mungo beans, mature seeds, raw",
    "toor": "Pigeon peas (red gram), mature seeds, raw",
    "moong": "Mung beans, mature seeds, raw",
    "chana": "Chickpeas (garbanzo beans, bengal gram), mature seeds, raw",
    "rajma": "Beans, kidney, all types, mature seeds, raw",
    "sprouts": "Mung beans, mature seeds, sprouted, raw",
    "tofu": "Tofu, raw, firm, prepared with calcium sulfate",
    # Fats, coconut, sweeteners
    "oil": "Oil, peanut, salad or cooking",
    "coconut_oil": "Oil, coconut",
    "ghee": "Butter oil, anhydrous",
    "butter": "Butter, salted",
    "coconut": "Nuts, coconut meat, raw",
    "coconut_milk": "Nuts, coconut milk, raw (liquid expressed from grated meat and water)",
    "coconut_water": "Nuts, coconut water (liquid from coconuts)",
    "tamarind": "Tamarinds, raw",
    "sugar": "Sugars, granulated",
    "jaggery": "Sugars, brown",
    "honey": "Honey",
    # Dairy and eggs
    "milk": "Milk, whole, 3.25% milkfat, with added vitamin D",
    "milk_toned": "Milk, reduced fat, fluid, 2% milkfat, with added vitamin A and vitamin D",
    "curd": "Yogurt, plain, whole milk",
    "greek_yogurt": "Yogurt, Greek, plain, whole milk",
    "cream": "Cream, fluid, heavy whipping",
    "milk_powder": "Milk, dry, whole, with added vitamin D",
    "cheese": "Cheese, pasteurized process, American, without added vitamin D",
    "egg": "Egg, whole, raw, fresh",
    "egg_boiled": "Egg, whole, cooked, hard-boiled",
    "egg_white": "Egg, white, raw, fresh",
    # Meat and fish
    "chicken": "Chicken, broilers or fryers, meat only, raw",
    "chicken_breast_cooked": "Chicken, broilers or fryers, breast, meat only, cooked, roasted",
    "fried_chicken": "KFC, Fried Chicken, ORIGINAL RECIPE, Thigh, meat and skin with breading",
    "mutton": "Game meat, goat, raw",
    "lamb": 'Lamb, leg, whole (shank and sirloin), separable lean and fat, trimmed to 1/4" fat, choice, raw',
    "fish": "Fish, mackerel, king, raw",
    "prawn": "Crustaceans, shrimp, raw",
    "crab": "Crustaceans, crab, blue, raw",
    # Vegetables
    "onion": "Onions, raw",
    "tomato": "Tomatoes, red, ripe, raw, year round average",
    "potato": "Potatoes, flesh and skin, raw",
    "carrot": "Carrots, raw",
    "beans": "Beans, snap, green, raw",
    "cabbage": "Cabbage, raw",
    "cauliflower": "Cauliflower, raw",
    "brinjal": "Eggplant, raw",
    "okra": "Okra, raw",
    "drumstick": "Drumstick pods, raw",
    "pumpkin": "Pumpkin, raw",
    "bottle_gourd": "Gourd, white-flowered (calabash), raw",
    "ash_gourd": "Waxgourd, (chinese preserving melon), raw",
    "bitter_gourd": "Balsam-pear (bitter gourd), pods, raw",
    "spinach": "Spinach, raw",
    "greens": "Amaranth leaves, raw",
    "beetroot": "Beets, raw",
    "plantain": "Plantains, green, raw",
    "peas": "Peas, green, raw",
    "capsicum": "Peppers, sweet, green, raw",
    "yam": "Yam, raw",
    "taro": "Taro, raw",
    "cassava": "Cassava, raw",
    "mushroom": "Mushrooms, white, raw",
    "garlic": "Garlic, raw",
    "coriander": "Coriander (cilantro) leaves, raw",
    "cucumber": "Cucumber, with peel, raw",
    "sweet_potato": "Sweet potato, raw, unprepared",
    "corn": "Corn, sweet, yellow, raw",
    # Fruit
    "banana": "Bananas, raw",
    "apple": "Apples, raw, with skin",
    "orange": "Oranges, raw, all commercial varieties",
    "mango": "Mangos, raw",
    "papaya": "Papayas, raw",
    "guava": "Guavas, common, raw",
    "grapes": "Grapes, red or green (European type, such as Thompson seedless), raw",
    "watermelon": "Watermelon, raw",
    "pomegranate": "Pomegranates, raw",
    "pineapple": "Pineapple, raw, all varieties",
    "sapota": "Sapodilla, raw",
    "jackfruit": "Jackfruit, raw",
    "custard_apple": "Custard-apple, (bullock's-heart), raw",
    "muskmelon": "Melons, cantaloupe, raw",
    "dates": "Dates, deglet noor",
    "raisins": "Raisins, dark, seedless",
    "lemon_juice": "Lemon juice, raw",
    "orange_juice": "Orange juice, raw",
    # Nuts and seeds
    "peanut": "Peanuts, all types, raw",
    "peanut_roasted": "Peanuts, all types, dry-roasted, without salt",
    "cashew": "Nuts, cashew nuts, raw",
    "almond": "Nuts, almonds",
    "walnut": "Nuts, walnuts, english",
    "pistachio": "Nuts, pistachio nuts, raw",
    "sesame": "Seeds, sesame seeds, whole, dried",
    "peanut_butter": "Peanut butter, smooth style, without salt",
    # Ready-made
    "spice": "Spices, curry powder",
    "ketchup": "Catsup",
    "mayo": "Salad dressing, mayonnaise, regular",
    "soy_sauce": "Soy sauce made from soy (tamari)",
    "jam": "Jams and preserves",
    "whey": "Beverages, Protein powder whey based",
    "malt": "Beverages, Malted drink mix, natural, powder, dairy based.",
    "chocolate": "Candies, milk chocolate",
    "ice_cream": "Ice creams, vanilla",
    "cola": "Beverages, carbonated, cola, regular",
    "coffee": "Beverages, coffee, brewed, prepared with tap water",
    "tea": "Beverages, tea, black, brewed, prepared with tap water",
    "beer": "Alcoholic beverage, beer, regular, all",
    "spirits": "Alcoholic beverage, distilled, all (gin, rum, vodka, whiskey) 80 proof",
    "wine": "Alcoholic beverage, wine, table, red",
    "potato_chips": "Snacks, potato chips, plain, salted",
    "popcorn": "Snacks, popcorn, air-popped",
    "fries": "Fast foods, potato, french fried in vegetable oil",
    "pizza": "Pizza, cheese topping, regular crust, frozen, cooked",
    "marie": "Cookies, Marie biscuit",
    "glucose_biscuit": "Cookies, animal crackers (includes arrowroot, tea biscuits)",
    "cream_biscuit": "Cookies, chocolate sandwich, with creme filling, regular",
    "butter_biscuit": "Cookies, butter, commercially prepared, unenriched",
    "rusk": "Crackers, rusk toast",
    "cake": "Cake, sponge, commercially prepared",
    "doughnut": "Doughnuts, cake-type, plain, sugared or glazed",
}

# Not in the USDA table: (kcal, protein, carbohydrate, fat, fibre) per 100 g, rounded.
APPROX = {
    "ragi": (328, 7.3, 72.0, 1.3, 11.5),  # finger millet flour
    "paneer": (290, 19.0, 3.0, 22.5, 0.0),  # full-fat paneer
    "poha": (346, 6.6, 77.0, 1.2, 1.0),  # flattened rice
    "soya_chunks": (345, 52.0, 33.0, 0.5, 13.0),  # dry
    "sugarcane_juice": (65, 0.2, 16.0, 0.0, 0.0),
    "water": (0, 0.0, 0.0, 0.0, 0.0),
}

MEAT = {"chicken", "chicken_breast_cooked", "fried_chicken", "mutton", "lamb", "fish", "prawn", "crab"}
EGG = {"egg", "egg_boiled", "egg_white", "mayo", "cake", "doughnut"}
DAIRY = {
    "milk", "milk_toned", "curd", "greek_yogurt", "cream", "milk_powder", "cheese", "ghee", "butter", "paneer", "whey",
    "malt", "chocolate", "ice_cream", "pizza", "honey", "marie", "glucose_biscuit", "cream_biscuit", "butter_biscuit", "rusk",
}
# Energy from alcohol is not in protein, carbohydrate or fat, so the cross-check skips these.
ALCOHOL = {"beer", "spirits", "wine"}

CATEGORIES = (
    "STAPLE", "TIFFIN", "RICE_DISH", "CURRY", "VEG_SIDE", "NON_VEG", "EGG", "SNACK", "SWEET", "DRINK", "FRUIT", "DAIRY",
    "NUTS", "EXTRA", "MEAL",
)

GRAVY = "cup=150, ladle=75, bowl=250"
RICE = "cup=160, plate=320, bowl=250"
SIDE = "serving=80, cup=120, tbsp=15"
GLASS = "glass=250, cup=150"
DAB = "serving=30, tbsp=15, cup=120"

FOODS = []


def food(id, name, aka, cat, portions, recipe, makes=None, est=False, rank=None):
    """One food.

    portions: "piece=40, plate=80"; the first is what "1 idli" means.
    recipe:   "rice 100, urad 30, @sambar 150": grams of raw ingredients, or of another food (@id).
    makes:    grams of finished dish; left out, the ingredients' own weight.
    est:      True for food whose makeup varies a lot from kitchen to kitchen.
    rank:     1 for the everyday foods that should come first in a search.
    """
    assert cat in CATEGORIES, cat
    FOODS.append(dict(id=id, name=name, aka=aka, cat=cat, portions=portions, recipe=recipe, makes=makes, est=est, rank=rank))


# --- Staples -----------------------------------------------------------------------------------
food("rice_cooked", "Cooked rice", "rice, white rice, plain rice, steamed rice, sadam, saadam, soru, choru, annam, anna, chawal, bhat", "STAPLE", RICE, "rice 100", 280, rank=1)
food("rice_boiled", "Boiled rice (parboiled)", "ponni boiled rice, puzhungal arisi, matta rice, kerala rice, idli rice cooked", "STAPLE", RICE, "rice_parboiled 100", 290)
food("rice_brown", "Brown rice", "kaikuthal arisi, red rice, unpolished rice", "STAPLE", RICE, "rice_brown 100", 270)
food("millet_cooked", "Millet rice", "thinai, samai, varagu, kuthiraivali, kambu sadam, foxtail millet, little millet, kodo millet, siridhanyam, korralu", "STAPLE", RICE, "millet 100", 300)
food("ragi_kali", "Ragi kali", "ragi mudde, ragi ball, kezhvaragu kali, finger millet ball, ragi sangati", "STAPLE", "piece=150", "ragi 100", 300)
food("ragi_koozh", "Ragi koozh", "ragi porridge, kezhvaragu koozh, ragi malt, ragi java, ambali, kambu koozh", "STAPLE", "glass=250, cup=150", "ragi 30, curd 60, onion 10", 300)
food("rice_kanji", "Rice kanji", "pazhaya sadam, pazhaya soru, neeragaram, congee, ganji, rice porridge, pazhankanji, chaddannam", "STAPLE", "bowl=300, cup=150", "rice 60, curd 50, onion 15", 300)
food("chapati", "Chapati", "roti, chapathi, chappathi, phulka, pulka, wheat roti, sapati, rotti", "STAPLE", "piece=40", "atta 100, oil 3", 140, rank=1)
food("poori", "Poori", "puri, poori kizhangu poori", "STAPLE", "piece=28", "atta 100, oil 20", 140)
food("parotta", "Parotta", "parota, barotta, porotta, kerala parotta, malabar parotta, layered paratha, veechu parotta", "STAPLE", "piece=80", "maida 100, oil 22, sugar 2", 150, est=True)
food("paratha", "Plain paratha", "paratha, parantha, wheat parotta, triangle paratha", "STAPLE", "piece=60", "atta 100, oil 12", 145)
food("aloo_paratha", "Aloo paratha", "alu paratha, stuffed paratha, potato paratha, gobi paratha", "STAPLE", "piece=110", "atta 100, potato 120, oil 12", 260)
food("naan", "Naan", "plain naan, kulcha, tandoori naan", "STAPLE", "piece=90", "maida 100, curd 15, oil 5, sugar 2", 140, est=True)
food("butter_naan", "Butter naan", "garlic naan, butter kulcha, cheese naan", "STAPLE", "piece=98", "@naan 90, butter 8", est=True)
food("tandoori_roti", "Tandoori roti", "rumali roti, tandoor roti", "STAPLE", "piece=50", "atta 100", 135, est=True)
food("bread_white", "White bread", "bread, bread slice, milk bread, sandwich bread, toast", "STAPLE", "slice=25", "bread 100")
food("bread_brown", "Brown bread", "wheat bread, whole wheat bread, multigrain bread", "STAPLE", "slice=28", "bread_brown 100")
food("bun", "Bun", "pav, burger bun, plain bun, dinner roll", "STAPLE", "piece=50", "bun 100")
food("oats_milk", "Oats porridge with milk", "oats, oatmeal, oats kanji, porridge, masala oats", "STAPLE", "bowl=240, cup=160", "oats 40, milk 200", 240)
food("oats_water", "Oats cooked in water", "plain oats, oats with water", "STAPLE", "bowl=240, cup=160", "oats 40", 240)
food("cornflakes_milk", "Cornflakes with milk", "corn flakes, cereal, breakfast cereal, chocos, muesli", "STAPLE", "bowl=180", "cornflakes 30, milk 150", 180)

# --- Tiffin ------------------------------------------------------------------------------------
food("idli", "Idli", "idly, iddli, idli plain, rice idli, iddali", "TIFFIN", "piece=40", "rice_parboiled 100, urad 30", 330, rank=1)
food("mini_idli", "Mini idli", "button idli, sambar mini idli, ghee mini idli, fourteen idli", "TIFFIN", "piece=12, plate=170", "@idli 100")
food("sambar_idli", "Sambar idli", "idli dipped in sambar, sambar idly, dip idli", "TIFFIN", "plate=280", "@idli 80, @sambar 200")
food("rava_idli", "Rava idli", "rawa idli, sooji idli, semolina idli", "TIFFIN", "piece=50", "rava 100, curd 80, oil 6, cashew 4", 260)
food("podi_idli", "Podi idli", "idli with podi, ghee podi idli, fried idli", "TIFFIN", "piece=46", "@idli 100, @idli_podi 8, oil 6")
food("dosa", "Plain dosa", "dosa, dosai, thosai, dose, sada dosa, kal dosa, set dosa, dosha, attu", "TIFFIN", "piece=60", "rice 100, urad 30, oil 11", 226, rank=1)
food("ghee_roast", "Ghee roast dosa", "ghee dosa, nei dosai, paper roast, ghee roast, paper dosa, butter dosa, benne dose", "TIFFIN", "piece=110", "rice 100, urad 30, ghee 30", 240, est=True)
food("masala_dosa", "Masala dosa", "masal dosa, masala dosai, mysore masala dosa, masale dose, aloo dosa", "TIFFIN", "piece=204", "@dosa 100, @potato_masala 100, oil 4", est=True)
food("onion_dosa", "Onion dosa", "vengaya dosai, onion roast, onion uttapam thin", "TIFFIN", "piece=120", "@dosa 90, onion 30, oil 3")
food("rava_dosa", "Rava dosa", "rawa dosa, onion rava dosa, rava roast, sooji dosa", "TIFFIN", "piece=90", "rava 50, rice_flour 50, maida 15, oil 20, onion 20", 200, est=True)
food("egg_dosa", "Egg dosa", "mutta dosa, muttai dosai, egg roast dosa", "TIFFIN", "piece=118", "@dosa 70, egg 50, oil 3", 118)
food("wheat_dosa", "Wheat dosa", "godhumai dosai, godhuma dosa, atta dosa, instant wheat dosa", "TIFFIN", "piece=70", "atta 100, rice_flour 20, oil 10", 230)
food("ragi_dosa", "Ragi dosa", "kezhvaragu dosai, finger millet dosa, ragi roti, ragi adai", "TIFFIN", "piece=70", "ragi 70, rice_flour 20, urad 15, oil 8", 200)
food("neer_dosa", "Neer dosa", "neer dose, neeru dose", "TIFFIN", "piece=40", "rice 100, coconut 10, oil 6", 260)
food("uthappam", "Uthappam", "uttapam, oothappam, onion uthappam, tomato uthappam, uttappa", "TIFFIN", "piece=120", "rice 100, urad 30, onion 40, tomato 20, oil 10", 290)
food("adai", "Adai", "adai dosa, paruppu adai, dal dosa, adai avial", "TIFFIN", "piece=80", "rice 60, toor 20, chana 20, urad 10, oil 10", 240)
food("pesarattu", "Pesarattu", "moong dal dosa, green gram dosa, pesara dosa, pesarattu upma", "TIFFIN", "piece=80", "moong 100, rice 15, oil 10", 230)
food("appam", "Appam", "aappam, palappam, hoppers, kallappam, vellayappam", "TIFFIN", "piece=60", "rice 100, coconut_milk 30, sugar 3", 280)
food("idiyappam", "Idiyappam", "string hoppers, nool puttu, noolappam, shavige, semige, idiappam", "TIFFIN", "piece=35", "rice_flour 100", 250)
food("puttu", "Puttu", "pittu, kuzha puttu, arisi puttu, rice puttu, ragi puttu", "TIFFIN", "piece=120, cup=100", "rice_flour 100, coconut 30", 200)
food("paniyaram", "Kuzhi paniyaram", "paniyaram, paddu, gunta ponganalu, appe, kara paniyaram, guliyappa", "TIFFIN", "piece=20", "rice 100, urad 30, onion 20, oil 15", 300)
food("pongal", "Ven pongal", "pongal, khara pongal, ghee pongal, katte pongali, huggi, venn pongal", "TIFFIN", "cup=200, plate=300", "rice 100, moong 40, ghee 20, cashew 8", 600, rank=1)
food("upma", "Rava upma", "upma, uppuma, uppittu, rava uppma, sooji upma, uppumavu", "TIFFIN", "cup=200, plate=300", "rava 100, oil 15, onion 40, carrot 20, peanut 5", 420, rank=1)
food("rava_kichadi", "Rava kichadi", "kichadi, khara bath, tomato bath, vegetable upma, masala upma", "TIFFIN", "cup=200, plate=300", "rava 100, oil 12, ghee 8, onion 40, tomato 40, carrot 30, peas 20", 460)
food("semiya_upma", "Semiya upma", "vermicelli upma, semiya kichadi, shavige bath, semiya", "TIFFIN", "cup=200, plate=300", "pasta 100, oil 15, onion 40, carrot 20", 380)
food("aval_upma", "Aval upma", "poha, aval, atukulu upma, avalakki, beaten rice upma, kanda poha, avalakki bath", "TIFFIN", "cup=150, plate=250", "poha 100, oil 12, onion 40, peanut 12, potato 30", 330)
food("sevai", "Lemon sevai", "sevai, rice noodles, santhakai, idiyappam upma, coconut sevai, shavige", "TIFFIN", "cup=150, plate=250", "rice_flour 100, oil 10, peanut 8", 270)
food("potato_masala", "Potato masala", "poori masala, poori kizhangu, aloo masala, urulaikizhangu masala, dosa masala, bhaji, aloo sabzi", "TIFFIN", "cup=150, serving=100", "potato 300, onion 100, oil 15, chana 5, spice 3", 400)
food("vada", "Medu vada", "vada, vadai, ulundu vadai, uzhunnu vada, garelu, uddina vade, wada, medhu vadai", "TIFFIN", "piece=45", "urad 100, oil 30", 200, rank=1)
food("sambar_vada", "Sambar vada", "sambar vadai, vada sambar, rasa vada", "TIFFIN", "plate=240", "@vada 90, @sambar 150")
food("curd_vada", "Curd vada", "thayir vadai, dahi vada, perugu vada, mosaru vade", "TIFFIN", "plate=213", "@vada 90, curd 120, sugar 3")
food("masala_vada", "Masala vada", "paruppu vadai, chana dal vada, aama vadai, masal vadai, chattambade, dal vada", "TIFFIN", "piece=30", "chana 100, onion 30, oil 25", 190)
food("bread_omelette", "Bread omelette", "bread omlet, egg sandwich, egg toast, french toast", "TIFFIN", "serving=165", "bread 50, egg 100, oil 8, onion 15", 165)
food("veg_sandwich", "Vegetable sandwich", "sandwich, veg sandwich, bombay sandwich, cheese sandwich, grilled sandwich", "TIFFIN", "piece=168", "bread 60, butter 8, cucumber 30, tomato 30, potato 30, cheese 10", 168, est=True)

# --- Rice dishes -------------------------------------------------------------------------------
food("curd_rice", "Curd rice", "thayir sadam, thayir saadam, mosaranna, perugannam, daddojanam, bagalabath, yogurt rice", "RICE_DISH", "cup=200, plate=350", "rice 100, curd 250, milk 100, oil 5", 650, rank=1)
food("lemon_rice", "Lemon rice", "elumichai sadam, chitranna, nimmakaya pulihora, lemon bath, chitrannam", "RICE_DISH", RICE, "rice 100, oil 15, peanut 15, chana 8", 300)
food("tamarind_rice", "Tamarind rice", "puliyodarai, puliyogare, pulihora, puli sadam, puliyodharai, puli choru", "RICE_DISH", RICE, "rice 100, oil 20, peanut 15, tamarind 15, chana 8, jaggery 3", 310)
food("coconut_rice", "Coconut rice", "thengai sadam, kobbari annam, kayi anna, thengai saadam", "RICE_DISH", RICE, "rice 100, coconut 50, oil 10, cashew 10, chana 8", 330)
food("tomato_rice", "Tomato rice", "thakkali sadam, tomato bath, tomato pulao, thakkali saadam", "RICE_DISH", RICE, "rice 100, tomato 150, onion 50, oil 15", 380)
food("sambar_rice", "Sambar rice", "sambar sadam, bisi bele bath, bisibelabath, sambar saadam, kadamba sadam, bisibele huli anna", "RICE_DISH", "cup=200, plate=350", "rice 100, toor 50, carrot 50, beans 50, drumstick 50, oil 10, ghee 10, tamarind 10", 700)
food("rasam_rice", "Rasam rice", "rasam sadam, saaru anna, chaaru annam, rasam saadam", "RICE_DISH", "plate=350, cup=200", "@rice_cooked 200, @rasam 150")
food("dal_rice", "Dal rice", "paruppu sadam, pappu annam, dal chawal, nei paruppu sadam, paruppu saadam", "RICE_DISH", "plate=305, cup=200", "@rice_cooked 200, @dal 100, ghee 5")
food("ghee_rice", "Ghee rice", "nei choru, nei sadam, neychoru, ghee bhat", "RICE_DISH", RICE, "rice 100, ghee 15, onion 30, cashew 6", 300)
food("jeera_rice", "Jeera rice", "cumin rice, zeera rice", "RICE_DISH", RICE, "rice 100, oil 8, ghee 4", 290, est=True)
food("veg_pulao", "Vegetable pulao", "pulao, pulav, veg pulao, veg palav, peas pulao, bagara rice, palav", "RICE_DISH", RICE, "rice 100, carrot 40, peas 40, beans 30, oil 12, ghee 5, onion 40", 400)
food("khichdi", "Dal khichdi", "khichdi, kichdi, moong dal khichdi, khichadi", "RICE_DISH", "cup=200, plate=350", "rice 70, moong 50, ghee 10, onion 30", 520)
food("veg_biryani", "Vegetable biryani", "veg biryani, veg biriyani, veg dum biryani, mushroom biryani, paneer biryani", "RICE_DISH", "plate=350, cup=180", "rice 100, carrot 40, beans 40, peas 40, oil 18, ghee 5, onion 50, curd 20", 400, est=True)
food("chicken_biryani", "Chicken biryani", "biryani, biriyani, briyani, chicken biriyani, dum biryani, hyderabadi biryani, ambur biryani, dindigul biryani, kozhi biryani, thalappakatti biryani", "RICE_DISH", "plate=400, cup=200", "rice 100, chicken 120, oil 20, ghee 8, onion 60, curd 30, tomato 30", 430, est=True, rank=1)
food("mutton_biryani", "Mutton biryani", "mutton biriyani, goat biryani, mutton dum biryani, aattu kari biryani", "RICE_DISH", "plate=400, cup=200", "rice 100, mutton 80, lamb 40, oil 22, ghee 10, onion 60, curd 30, tomato 30", 430, est=True)
food("egg_biryani", "Egg biryani", "egg biriyani, muttai biryani", "RICE_DISH", "plate=400, cup=200", "rice 100, egg_boiled 50, oil 18, ghee 6, onion 60, curd 20, tomato 30", 400, est=True)
food("kuska", "Kuska", "plain biryani, biryani rice, kushka, empty biryani, khuska", "RICE_DISH", "plate=350, cup=180", "rice 100, oil 18, ghee 6, onion 50", 320, est=True)
food("veg_fried_rice", "Veg fried rice", "fried rice, vegetable fried rice, schezwan fried rice, gobi fried rice", "RICE_DISH", "plate=350, cup=180", "rice 100, oil 15, carrot 30, beans 30, cabbage 30, soy_sauce 10", 340, est=True)
food("egg_fried_rice", "Egg fried rice", "egg rice, muttai fried rice", "RICE_DISH", "plate=350, cup=180", "rice 100, oil 16, egg 50, carrot 20, cabbage 30, soy_sauce 10", 380, est=True)
food("chicken_fried_rice", "Chicken fried rice", "chicken rice, schezwan chicken fried rice, mixed fried rice", "RICE_DISH", "plate=350, cup=180", "rice 100, oil 16, chicken 70, egg 25, carrot 20, cabbage 30, soy_sauce 10", 400, est=True)
food("veg_noodles", "Veg noodles", "noodles, hakka noodles, chow mein, schezwan noodles, vegetable noodles", "RICE_DISH", "plate=350, cup=180", "noodles 100, oil 15, cabbage 50, carrot 30, capsicum 20, soy_sauce 10", 380, est=True)
food("chicken_noodles", "Chicken noodles", "egg noodles, chicken hakka noodles, chicken chow mein, mixed noodles", "RICE_DISH", "plate=350, cup=180", "noodles 100, oil 16, chicken 70, egg 25, cabbage 40, carrot 20, soy_sauce 10", 420, est=True)
food("instant_noodles", "Instant noodles", "maggi, masala noodles, ramen, yippee, top ramen, cup noodles", "RICE_DISH", "packet=280", "instant_noodles 70", 280, est=True)
food("pasta", "Pasta in tomato sauce", "pasta, macaroni, spaghetti, red sauce pasta, white sauce pasta", "RICE_DISH", "plate=300, cup=180", "pasta 100, oil 12, tomato 120, cheese 15, onion 30", 380, est=True)

# --- Sambar, rasam, gravies --------------------------------------------------------------------
food("sambar", "Sambar", "sambhar, saambar, huli, pappu charu, tiffin sambar, kuzhambu, vengaya sambar, murungakkai sambar", "CURRY", GRAVY, "toor 100, drumstick 80, brinjal 60, carrot 50, pumpkin 60, onion 80, tomato 70, oil 15, tamarind 15, spice 15", 1100, rank=1)
food("rasam", "Rasam", "saaru, chaaru, charu, tomato rasam, pepper rasam, milagu rasam, paruppu rasam, tili saaru", "CURRY", "cup=150, ladle=75, glass=200", "toor 15, tomato 100, tamarind 10, oil 5, spice 8, garlic 5", 800, rank=1)
food("dal", "Dal (plain paruppu)", "dal, paruppu, pappu, dhal, boiled dal, mudda pappu, toor dal, parippu", "CURRY", "cup=150, ladle=75, tbsp=20", "toor 100, ghee 5", 400, rank=1)
food("dal_tadka", "Dal tadka", "dal fry, tadka dal, yellow dal, tomato pappu, masoor dal", "CURRY", GRAVY, "toor 100, oil 20, onion 50, tomato 50", 450)
food("keerai_masiyal", "Keerai masiyal", "keerai, spinach dal, palak dal, keerai kadaiyal, pappu koora, keerai kootu, soppu saaru, greens dal", "CURRY", "cup=120, ladle=75", "greens 300, toor 40, oil 6, garlic 5", 400)
food("mor_kuzhambu", "Mor kuzhambu", "more kulambu, majjige huli, pulissery, moru curry, majjiga pulusu, mor kulambu, kadhi", "CURRY", GRAVY, "curd 300, coconut 40, ash_gourd 150, oil 8, chana 8", 550)
food("vatha_kuzhambu", "Vatha kuzhambu", "vathal kulambu, puli kuzhambu, kara kuzhambu, kara kulambu, pulusu, poondu kuzhambu, vendakkai puli kuzhambu, theeyal", "CURRY", "ladle=60, cup=150", "oil 40, onion 100, garlic 20, tamarind 30, tomato 50, brinjal 100, spice 20, jaggery 5", 500)
food("ennai_kathirikai", "Ennai kathirikai", "brinjal curry, ennai kathirikkai kuzhambu, gutti vankaya, baingan masala, badanekai ennegayi", "CURRY", "cup=150, ladle=75", "brinjal 300, oil 40, peanut 20, sesame 10, tamarind 15, onion 60, coconut 20", 450)
food("tomato_thokku", "Tomato thokku", "thakkali thokku, tomato kuzhambu, tomato curry, thakkali kuzhambu, tomato gojju", "CURRY", "tbsp=20, cup=150", "tomato 400, onion 100, oil 25, spice 10", 380)
food("veg_kurma", "Vegetable kurma", "kurma, veg kurma, korma, vegetable korma, saagu, veg saagu, mixed veg curry, veg curry, vegetable stew", "CURRY", GRAVY, "potato 100, carrot 80, beans 60, peas 50, coconut 50, cashew 10, oil 25, onion 80, tomato 60", 620)
food("salna", "Salna", "parotta salna, chalna, empty salna, plain gravy", "CURRY", GRAVY, "oil 30, onion 100, tomato 100, coconut 40, peanut 10, spice 15", 700, est=True)
food("chana_masala", "Chana masala", "chole, channa masala, kadalai curry, kondakadalai kuzhambu, chickpea curry, kadala curry", "CURRY", GRAVY, "chana 100, oil 20, onion 80, tomato 80", 420)
food("rajma", "Rajma", "rajma masala, kidney bean curry, rajma curry", "CURRY", GRAVY, "rajma 100, oil 18, onion 80, tomato 80", 430)
food("green_gram_curry", "Green gram curry", "pachai payaru curry, moong curry, cherupayar curry, pesalu curry, hesaru kalu", "CURRY", GRAVY, "moong 100, coconut 30, oil 10, onion 40", 420)
food("paneer_butter_masala", "Paneer butter masala", "paneer makhani, pbm, paneer masala, shahi paneer, paneer tikka masala, matar paneer", "CURRY", "cup=200, serving=150", "paneer 200, butter 30, cream 40, tomato 250, onion 80, cashew 20, oil 15", 600, est=True)
food("palak_paneer", "Palak paneer", "spinach paneer, saag paneer", "CURRY", "cup=200, serving=150", "paneer 150, spinach 300, oil 20, onion 60, cream 15", 480, est=True)
food("kadai_paneer", "Kadai paneer", "paneer capsicum, chilli paneer, paneer do pyaza", "CURRY", "cup=200, serving=150", "paneer 200, capsicum 100, onion 100, tomato 150, oil 30", 520, est=True)
food("dal_makhani", "Dal makhani", "dal makhni, black dal, maa ki dal", "CURRY", "cup=200, serving=150", "urad 80, rajma 20, butter 30, cream 40, tomato 100, oil 10", 550, est=True)
food("aloo_gobi", "Aloo gobi", "potato cauliflower curry, gobi masala, aloo matar, cauliflower curry", "CURRY", GRAVY, "potato 200, cauliflower 250, oil 25, onion 60, tomato 60", 520)
food("mushroom_masala", "Mushroom masala", "mushroom curry, kalan masala, mushroom gravy, kaalan", "CURRY", GRAVY, "mushroom 300, oil 20, onion 100, tomato 80, coconut 15", 430)
food("soya_curry", "Soya chunks curry", "meal maker, soya, soy chunks, nutrela, soya nuggets, meal maker curry, soya chunks", "CURRY", GRAVY, "soya_chunks 100, oil 10, onion 40, tomato 30", 420, est=True)

# --- Vegetable sides ---------------------------------------------------------------------------
food("beans_poriyal", "Beans poriyal", "beans thoran, beans palya, beans fry, french beans, avarakkai poriyal, kothavarangai poriyal, poriyal", "VEG_SIDE", SIDE, "beans 300, coconut 25, oil 10, urad 5", 300, rank=1)
food("cabbage_poriyal", "Cabbage poriyal", "muttaikose poriyal, cabbage thoran, cabbage palya, kosu poriyal, cabbage fry", "VEG_SIDE", SIDE, "cabbage 300, coconut 25, oil 10, moong 10", 290)
food("carrot_poriyal", "Carrot poriyal", "carrot thoran, carrot palya, carrot fry, carrot beans poriyal", "VEG_SIDE", SIDE, "carrot 300, coconut 25, oil 10", 290)
food("beetroot_poriyal", "Beetroot poriyal", "beetroot thoran, beetroot palya, beetroot fry", "VEG_SIDE", SIDE, "beetroot 300, coconut 25, oil 10", 290)
food("potato_fry", "Potato fry", "urulaikizhangu varuval, aloo fry, potato roast, potato poriyal, bangaladumpa fry, potato podimas, urulai roast", "VEG_SIDE", SIDE, "potato 300, oil 25", 260)
food("raw_banana_fry", "Raw banana fry", "vazhakkai varuval, vazhakkai poriyal, plantain fry, aratikaya fry, balekai palya, vazhakkai podimas", "VEG_SIDE", SIDE, "plantain 300, oil 22", 270)
food("okra_fry", "Okra fry", "vendakkai poriyal, ladies finger fry, bhindi fry, bendakaya fry, bendekai palya, vendakkai varuval, lady's finger", "VEG_SIDE", SIDE, "okra 300, oil 20, onion 40", 260)
food("brinjal_fry", "Brinjal fry", "kathirikai poriyal, kathirikkai varuval, vankaya fry, badanekai palya, eggplant fry, kathirikai", "VEG_SIDE", SIDE, "brinjal 300, oil 22, onion 40", 270)
food("keerai_poriyal", "Keerai poriyal", "greens stir fry, spinach poriyal, thotakura fry, cheera thoran, soppu palya, murungai keerai poriyal", "VEG_SIDE", SIDE, "greens 300, coconut 20, oil 8, onion 30", 230)
food("cauliflower_fry", "Cauliflower fry", "gobi fry, cauliflower poriyal, cauliflower roast, gobi pepper fry", "VEG_SIDE", SIDE, "cauliflower 300, oil 20, onion 40", 270)
food("yam_roast", "Yam roast", "senai kizhangu varuval, chena fry, suran fry, kanda fry, senai roast, karunai kizhangu", "VEG_SIDE", SIDE, "yam 300, oil 25", 250)
food("colocasia_roast", "Colocasia roast", "seppankizhangu varuval, arbi fry, chamadumpa fry, taro roast, seppankizhangu roast", "VEG_SIDE", SIDE, "taro 300, oil 25", 250)
food("bitter_gourd_fry", "Bitter gourd fry", "pavakkai varuval, pavakkai poriyal, karela fry, kakarakaya fry, hagalakayi palya, pavakkai pitlai", "VEG_SIDE", SIDE, "bitter_gourd 300, oil 25, onion 50, jaggery 5", 240)
food("kootu", "Kootu", "chow chow kootu, cabbage kootu, pudalangai kootu, kootu curry, poosanikai kootu, sorakkai kootu, molagootal, kuttu", "VEG_SIDE", "cup=120, ladle=75", "bottle_gourd 300, moong 50, coconut 30, oil 5", 500, rank=1)
food("aviyal", "Aviyal", "avial, aviyal curry", "VEG_SIDE", "cup=120, serving=80", "yam 80, plantain 80, drumstick 60, carrot 60, beans 60, ash_gourd 60, coconut 80, curd 60, coconut_oil 15", 520)
food("salad", "Vegetable salad", "salad, cucumber salad, kosambari, green salad, onion tomato cucumber, kachumber, vellarikkai", "VEG_SIDE", "cup=120, plate=200", "cucumber 100, tomato 60, onion 30, carrot 30", 220)
food("raita", "Raita", "onion raita, thayir pachadi, cucumber raita, perugu pachadi, mosaru bajji, boondi raita, thayir vengayam", "VEG_SIDE", "cup=120, tbsp=20", "curd 200, onion 50, cucumber 50", 300)
food("boiled_vegetables", "Boiled vegetables", "steamed vegetables, veg boiled, sauteed vegetables", "VEG_SIDE", "cup=150", "carrot 80, beans 80, cauliflower 80", 240)
food("sweet_potato", "Boiled sweet potato", "sakkaravalli kizhangu, sweet potato, shakarkandi, chilakada dumpa, genasu", "VEG_SIDE", "medium=130", "sweet_potato 100")
food("boiled_corn", "Boiled sweet corn", "sweet corn, corn cob, makka cholam, corn, butta, mokka jonna", "VEG_SIDE", "cup=150, piece=100", "corn 100")
food("boiled_tapioca", "Boiled tapioca", "maravalli kizhangu, kappa, cassava, kuchi kizhangu, karra pendalam", "VEG_SIDE", "cup=150", "cassava 100")
food("sprouts", "Sprouts", "moong sprouts, sprouted green gram, mulaikattiya payaru, molakalu, sprouted moong", "VEG_SIDE", "cup=100", "sprouts 100")
food("gobi_65", "Gobi 65", "cauliflower 65, gobi pakoda, cauliflower fry (deep fried)", "VEG_SIDE", "plate=200, piece=15", "cauliflower 300, cornflour 30, maida 30, oil 45", 330, est=True)
food("gobi_manchurian", "Gobi manchurian", "cauliflower manchurian, gobi manjurian, veg manchurian, baby corn manchurian", "VEG_SIDE", "plate=250", "cauliflower 300, maida 40, cornflour 40, oil 55, onion 40, soy_sauce 15, ketchup 15", 430, est=True)
food("paneer_tikka", "Paneer tikka", "paneer 65, paneer fry, grilled paneer", "VEG_SIDE", "plate=200, piece=30", "paneer 200, curd 40, capsicum 50, onion 50, oil 12", 320, est=True)

# --- Chicken, mutton, fish ---------------------------------------------------------------------
food("chicken_curry", "Chicken curry", "chicken, chicken kuzhambu, chicken gravy, kozhi kuzhambu, kodi kura, koli saaru, chicken masala, nattu kozhi kuzhambu, chicken kulambu", "NON_VEG", GRAVY, "chicken 500, onion 150, tomato 100, oil 40, coconut 30, garlic 20, spice 20", 850, rank=1)
food("chicken_chettinad", "Chicken Chettinad", "chettinad chicken, pepper chicken gravy, chicken kadai, kadai chicken, andhra chicken curry", "NON_VEG", GRAVY, "chicken 500, oil 70, coconut 50, onion 200, tomato 100, spice 25", 900, est=True)
food("chicken_fry", "Chicken fry", "kozhi varuval, chicken roast, chicken varuval, kodi vepudu, chicken sukka, chicken chukka, pepper chicken, chicken pepper fry", "NON_VEG", "serving=120, cup=150, piece=30", "chicken 500, oil 40, onion 150, spice 15", 520)
food("chicken_65", "Chicken 65", "chicken pakoda, chicken lollipop, chicken popcorn", "NON_VEG", "plate=200, piece=25", "chicken 500, cornflour 30, maida 20, egg 25, curd 30, oil 55", 480, est=True)
food("grilled_chicken", "Grilled chicken", "tandoori chicken, barbecue chicken, bbq chicken, tangdi kabab, roast chicken, al faham, rotisserie chicken", "NON_VEG", "piece=100, quarter=200, half=400", "chicken 500, curd 60, oil 15, spice 10", 380, est=True)
food("chicken_tikka", "Chicken tikka", "chicken kabab, chicken kebab, malai tikka, seekh kabab", "NON_VEG", "plate=180, piece=30", "@grilled_chicken 100", est=True)
food("chicken_breast", "Chicken breast (cooked)", "boiled chicken, grilled chicken breast, steamed chicken, plain chicken", "NON_VEG", "serving=100, piece=120", "chicken_breast_cooked 100")
food("butter_chicken", "Butter chicken", "murgh makhani, chicken tikka masala, chicken butter masala", "NON_VEG", "cup=200, serving=150", "chicken 400, butter 40, cream 60, tomato 250, onion 80, cashew 20, oil 20", 800, est=True)
food("chilli_chicken", "Chilli chicken", "chili chicken, chicken manchurian, dragon chicken, garlic chicken", "NON_VEG", "plate=220", "chicken 400, cornflour 30, maida 20, oil 50, capsicum 60, onion 60, soy_sauce 20, ketchup 15", 520, est=True)
food("fried_chicken", "Fried chicken (crispy)", "kfc, crispy chicken, broasted chicken, chicken bucket, hot and crispy", "NON_VEG", "piece=100", "fried_chicken 100", est=True)
food("mutton_curry", "Mutton curry", "mutton, mutton kuzhambu, mutton gravy, aattu kari kuzhambu, mamsam kura, mutton masala, goat curry, mutton kulambu", "NON_VEG", GRAVY, "mutton 350, lamb 150, oil 45, onion 150, tomato 100, coconut 40, garlic 20, spice 20", 850)
food("mutton_chukka", "Mutton chukka", "mutton sukka, mutton fry, mutton varuval, mutton roast, mutton pepper fry, kari varuval", "NON_VEG", "serving=120, cup=150", "mutton 350, lamb 150, oil 45, onion 100, spice 15", 450)
food("fish_curry", "Fish curry", "fish, meen kuzhambu, meen curry, chepala pulusu, fish kulambu, fish gravy, meen kolambu, meen saaru", "NON_VEG", GRAVY, "fish 400, oil 35, onion 100, tomato 100, tamarind 20, coconut 30, spice 20", 800)
food("fish_fry", "Fish fry", "meen varuval, fish varuval, vanjaram fry, chepa vepudu, meen porichathu, fried fish, nethili fry, sankara fry", "NON_VEG", "piece=80, serving=120", "fish 400, oil 40, rice_flour 15, spice 10", 360)
food("prawn_masala", "Prawn masala", "eral thokku, prawn curry, royyala kura, shrimp curry, chemmeen curry, prawn gravy, eral kuzhambu", "NON_VEG", GRAVY, "prawn 300, oil 35, onion 150, tomato 100, coconut 20, spice 15", 520)
food("prawn_fry", "Prawn fry", "eral varuval, royyala vepudu, shrimp fry, prawn roast", "NON_VEG", "serving=100", "prawn 300, oil 30, spice 10", 240)
food("crab_masala", "Crab masala", "nandu kuzhambu, crab curry, nandu masala, peethala kura", "NON_VEG", GRAVY, "crab 300, oil 35, onion 150, tomato 100, coconut 30", 560)
food("chicken_soup", "Chicken soup", "chicken clear soup, kozhi soup, aattu kaal soup, mutton soup, paya soup, bone soup", "NON_VEG", "bowl=200", "chicken 80, onion 30, oil 4, garlic 5", 400)

# --- Eggs --------------------------------------------------------------------------------------
food("boiled_egg", "Boiled egg", "egg, muttai, avicha muttai, hard boiled egg, guddu, motte, anda, mutta", "EGG", "piece=50", "egg_boiled 100", rank=1)
food("egg_white", "Egg white (boiled)", "egg whites, white of egg", "EGG", "piece=33", "egg_white 100")
food("omelette", "Omelette", "omlet, omelet, egg omelette, muttai omelette, plain omelette, masala omelette", "EGG", "piece=58", "egg 100, oil 7, onion 20", 115)
food("fried_egg", "Half boil", "fried egg, bullseye, half boiled egg, sunny side up, egg fry, full boil, poached egg", "EGG", "piece=50", "egg 50, oil 4", 50)
food("egg_podimas", "Egg podimas", "egg bhurji, scrambled egg, muttai podimas, egg burji, anda bhurji, egg poriyal", "EGG", "serving=160, cup=160", "egg 100, oil 10, onion 50, tomato 20", 160)
food("egg_curry", "Egg curry", "muttai kuzhambu, egg masala, egg gravy, kodi guddu pulusu, anda curry, egg roast, mutta curry", "EGG", "cup=150, bowl=300", "egg_boiled 100, onion 80, tomato 60, oil 15, coconut 15", 300)

# --- Snacks ------------------------------------------------------------------------------------
food("bajji", "Bajji", "onion bajji, plantain bajji, vazhakkai bajji, molaga bajji, mirchi bajji, potato bajji, bhajji, bajjilu", "SNACK", "piece=30", "besan 60, rice_flour 10, plantain 50, onion 50, oil 28", 185)
food("pakoda", "Onion pakoda", "pakora, pakoda, pakkavada, pakodi, vengaya pakoda, ulli pakodi, kanda bhaji, medhu pakoda", "SNACK", "cup=60, piece=12, plate=120", "besan 100, onion 150, oil 50", 250)
food("bonda", "Urad bonda", "bonda, ulundu bonda, mysore bonda, mangalore bonda, goli baje", "SNACK", "piece=30", "urad 100, oil 28", 200)
food("potato_bonda", "Potato bonda", "aloo bonda, urulai bonda, batata vada, urulaikizhangu bonda", "SNACK", "piece=50", "potato 200, besan 60, onion 30, oil 28", 300)
food("samosa", "Samosa", "aloo samosa, onion samosa, veg samosa, punjabi samosa", "SNACK", "piece=80", "maida 100, potato 150, peas 30, oil 45", 300, est=True)
food("cutlet", "Vegetable cutlet", "veg cutlet, cutlet, aloo tikki, veg patty", "SNACK", "piece=60", "potato 200, carrot 50, peas 30, bread 30, oil 30", 300)
food("veg_puff", "Vegetable puff", "veg puff, puffs, puff, curry puff, veg patties", "SNACK", "piece=80", "maida 50, butter 22, potato 25, onion 10", 100, est=True)
food("egg_puff", "Egg puff", "egg puffs, chicken puff, mutta puffs", "SNACK", "piece=90", "maida 50, butter 22, egg_boiled 25, onion 10", 105, est=True)
food("murukku", "Murukku", "chakli, murukulu, jantikalu, chakkuli, thenkuzhal, mullu murukku, kai murukku", "SNACK", "piece=15, handful=30", "rice_flour 100, urad 20, butter 10, oil 30", 150)
food("mixture", "Mixture", "bombay mixture, chivda, kara mixture, madras mixture, namkeen, sev, kara sev, boondi, omapodi, kara boondi", "SNACK", "handful=30, cup=50, tbsp=8", "besan 50, peanut 20, poha 15, oil 30", 110)
food("banana_chips", "Banana chips", "nendran chips, kerala chips, plantain chips, vazhakkai chips, upperi", "SNACK", "handful=30, cup=40", "plantain 180, coconut_oil 30", 100)
food("potato_chips", "Potato chips", "chips, lays, wafers, potato wafers, kurkure", "SNACK", "packet=30, handful=20", "potato_chips 100")
food("sundal", "Sundal", "chana sundal, kondakadalai sundal, guggillu, usli, chickpea sundal, boiled chana, pattani sundal", "SNACK", "cup=100", "chana 100, coconut 15, oil 5", 240)
food("boiled_peanuts", "Boiled peanuts", "avicha verkadalai, boiled groundnut, avicha kadalai, udakabettina palli", "SNACK", "cup=100, handful=40", "peanut 100", 160)
food("pori", "Puffed rice", "pori, murmura, mamra, borugulu, kara pori, mandakki", "SNACK", "cup=15", "rice_puffed 100")
food("bhel_puri", "Bhel puri", "bhel, sev puri, masala puri, churumuri, jhal muri", "SNACK", "plate=130", "rice_puffed 30, potato 30, onion 20, tomato 20, peanut 8, besan 10, oil 4, jaggery 8, tamarind 8", 140, est=True)
food("pani_puri", "Pani puri", "golgappa, puchka, pani poori, gol gappa", "SNACK", "piece=20, plate=120", "rava 25, oil 12, potato 60, chana 10, tamarind 5", 200, est=True)
food("pav_bhaji", "Pav bhaji", "pav bhaji plate, bhaji pav", "SNACK", "plate=350", "bun 100, potato 150, tomato 100, peas 40, butter 25, onion 50, capsicum 30", 480, est=True)
food("vada_pav", "Vada pav", "wada pav, bonda pav", "SNACK", "piece=130", "bun 50, potato 60, besan 15, oil 9", 130, est=True)
food("momos", "Momos", "veg momos, chicken momos, dumpling, dim sum, steamed momos", "SNACK", "piece=25, plate=150", "maida 100, cabbage 100, carrot 40, onion 30, oil 8", 300, est=True)
food("french_fries", "French fries", "fries, finger chips, potato fries", "SNACK", "medium=110, small=70, large=150", "fries 100", est=True)
food("veg_burger", "Veg burger", "burger, aloo tikki burger, veggie burger", "SNACK", "piece=170", "bun 60, potato 70, oil 12, mayo 10, onion 10, tomato 15", 170, est=True)
food("chicken_burger", "Chicken burger", "zinger burger, crispy chicken burger, non veg burger", "SNACK", "piece=177", "bun 60, fried_chicken 80, mayo 12, tomato 15, onion 10", 177, est=True)
food("pizza", "Pizza (cheese)", "pizza, margherita, veg pizza, cheese pizza, chicken pizza", "SNACK", "slice=95, personal=220", "pizza 100", est=True)
food("shawarma", "Shawarma", "chicken shawarma, shawarma roll, chicken roll, kathi roll, frankie, wrap, egg roll", "SNACK", "piece=200", "maida 60, chicken 90, mayo 20, oil 8, cabbage 30, onion 15", 200, est=True)
food("kothu_parotta", "Kothu parotta", "kothu parota, egg kothu parotta, chicken kothu parotta, kothu roti, chilli parotta, muttai parotta", "SNACK", "plate=350", "@parotta 200, egg 50, oil 15, onion 60, tomato 30, @salna 60", est=True)
food("popcorn", "Popcorn", "pop corn, butter popcorn, salted popcorn", "SNACK", "cup=10, bowl=30, tub=60", "popcorn 100, oil 15", 112, est=True)
food("tomato_soup", "Tomato soup", "cream of tomato, tomato shorba", "SNACK", "bowl=200", "tomato 300, butter 8, cornflour 8, sugar 5, cream 10", 400)
food("sweet_corn_soup", "Sweet corn soup", "veg soup, veg clear soup, hot and sour soup, manchow soup, vegetable soup", "SNACK", "bowl=200", "corn 100, cornflour 12, carrot 20, oil 3", 400, est=True)
food("marie_biscuit", "Marie biscuit", "biscuit, marie gold, tea biscuit, digestive biscuit", "SNACK", "piece=6", "marie 100", est=True)
food("glucose_biscuit", "Glucose biscuit", "parle g, tiger biscuit, milk bikis", "SNACK", "piece=5.5", "glucose_biscuit 100", est=True)
food("cream_biscuit", "Cream biscuit", "bourbon, oreo, cream biscuits, hide and seek, chocolate biscuit", "SNACK", "piece=11", "cream_biscuit 100", est=True)
food("butter_biscuit", "Butter biscuit", "good day, cookies, bakery biscuit, salt biscuit, osmania biscuit, cookie", "SNACK", "piece=10", "butter_biscuit 100", est=True)
food("rusk", "Rusk", "toast rusk, milk rusk, bread toast", "SNACK", "piece=10", "rusk 100", est=True)

# --- Sweets ------------------------------------------------------------------------------------
food("payasam", "Semiya payasam", "payasam, kheer, vermicelli kheer, pal payasam, paal payasam, payasa, javvarisi payasam, rice kheer", "SWEET", "cup=120, glass=200", "milk 500, pasta 40, sugar 70, ghee 8, cashew 8, raisins 8", 520)
food("paruppu_payasam", "Paruppu payasam", "moong dal payasam, pasi paruppu payasam, parippu pradhaman, kadalai paruppu payasam, hesaru bele payasa, pradhaman", "SWEET", "cup=120, glass=200", "moong 80, jaggery 150, coconut_milk 200, ghee 10, cashew 10", 800)
food("kesari", "Rava kesari", "kesari, kesari bath, sheera, sooji halwa, suji halwa, pineapple kesari", "SWEET", "serving=60, cup=120", "rava 100, sugar 150, ghee 60, cashew 10", 520)
food("sweet_pongal", "Sweet pongal", "sakkarai pongal, chakkara pongal, sihi pongal, sarkarai pongal", "SWEET", "cup=150, serving=100", "rice 100, moong 25, jaggery 150, ghee 40, cashew 10", 700)
food("gulab_jamun", "Gulab jamun", "gulab jamoon, jamun, kala jamun", "SWEET", "piece=40", "milk_powder 100, maida 25, ghee 5, oil 20, sugar 120", 300, est=True)
food("rasgulla", "Rasgulla", "rasagulla, rosogolla", "SWEET", "piece=50", "paneer 70, sugar 55", 220, est=True)
food("rasmalai", "Rasmalai", "ras malai, rasamalai", "SWEET", "piece=70", "paneer 60, milk 300, sugar 45", 280, est=True)
food("laddu", "Laddu", "boondi laddu, motichoor laddu, ladoo, tirupati laddu, besan laddu, laddoo", "SWEET", "piece=40", "besan 100, sugar 150, oil 45, ghee 10", 300, est=True)
food("rava_laddu", "Rava laddu", "rava ladoo, sooji laddu, coconut laddu", "SWEET", "piece=30", "rava 100, sugar 90, ghee 35, coconut 20, cashew 8", 250)
food("mysore_pak", "Mysore pak", "mysurpa, mysore pa, ghee mysore pak", "SWEET", "piece=30", "besan 100, sugar 200, ghee 200", 450, est=True)
food("jalebi", "Jalebi", "jilebi, jangiri, imarti, jangri", "SWEET", "piece=30", "maida 100, sugar 180, oil 40", 380, est=True)
food("carrot_halwa", "Carrot halwa", "gajar halwa, gajar ka halwa, beetroot halwa", "SWEET", "serving=80, cup=120", "carrot 500, milk 300, sugar 120, ghee 40", 500)
food("halwa", "Halwa", "tirunelveli halwa, wheat halwa, godhumai halwa, badam halwa, asoka halwa, bread halwa", "SWEET", "piece=40, serving=50", "atta 100, sugar 250, ghee 150", 550, est=True)
food("adhirasam", "Adhirasam", "ariselu, kajjaya, athirasam, anarsa", "SWEET", "piece=35", "rice_flour 100, jaggery 80, oil 25", 190)
food("kozhukattai", "Kozhukattai", "modak, kolukattai, kudumu, modakam, kadubu, poorna kozhukattai, sweet kozhukattai", "SWEET", "piece=30", "rice_flour 100, coconut 60, jaggery 60", 330)
food("poli", "Poli", "boli, holige, puran poli, bobbatlu, paruppu poli, obbattu", "SWEET", "piece=60", "maida 60, chana 60, jaggery 70, ghee 12", 230)
food("chikki", "Peanut chikki", "kadalai mittai, groundnut chikki, peanut candy, kadalai urundai, palli patti, chikki", "SWEET", "piece=25", "peanut_roasted 100, jaggery 100", 190)
food("coconut_burfi", "Coconut burfi", "thengai burfi, kobbari mithai, coconut barfi, thengai mittai", "SWEET", "piece=30", "coconut 100, sugar 100, ghee 10", 190)
food("peda", "Milk peda", "peda, pal kova, palkova, doodh peda, kova, khoa, milk sweet, burfi, milk burfi", "SWEET", "piece=20", "milk 1000, sugar 100", 300, est=True)
food("kaju_katli", "Kaju katli", "kaju barfi, cashew burfi, kaju katri", "SWEET", "piece=10", "cashew 100, sugar 60", 150, est=True)
food("sweet_bun", "Cream bun", "sweet bun, coconut bun, dilpasand, jam bun, bun butter jam, honey cake", "SWEET", "piece=90", "maida 50, sugar 15, butter 8, coconut 10", 90, est=True)
food("cake", "Cake (plain)", "sponge cake, tea cake, plum cake, cup cake, muffin", "SWEET", "slice=50", "cake 100", est=True)
food("pastry", "Pastry (cream cake)", "cream cake, black forest, birthday cake, chocolate cake, pastry", "SWEET", "piece=90", "cake 70, cream 20, sugar 10", est=True)
food("doughnut", "Doughnut", "donut", "SWEET", "piece=60", "doughnut 100", est=True)
food("chocolate", "Chocolate", "dairy milk, milk chocolate, chocolate bar, kitkat, five star, munch", "SWEET", "small bar=13, bar=50, piece=7", "chocolate 100", est=True)
food("ice_cream", "Ice cream", "vanilla ice cream, cone ice, cup ice cream, sundae, kulfi, ice", "SWEET", "scoop=65, cup=100", "ice_cream 100", est=True)
food("falooda", "Falooda", "faluda, jigarthanda", "SWEET", "glass=300", "milk 200, ice_cream 60, sugar 25, pasta 10", 300, est=True)

# --- Drinks ------------------------------------------------------------------------------------
food("coffee", "Coffee with milk and sugar", "coffee, filter coffee, kaapi, kapi, milk coffee, degree coffee, instant coffee, cappuccino, latte", "DRINK", "cup=150, small=100, glass=200", "milk 100, sugar 10, water 40", rank=1)
food("coffee_no_sugar", "Coffee with milk (no sugar)", "sugarless coffee, coffee without sugar, sugar free coffee", "DRINK", "cup=150, small=100, glass=200", "milk 100, water 50")
food("black_coffee", "Black coffee", "espresso, americano, decoction, kattan kaapi, black coffee no sugar", "DRINK", "cup=150", "coffee 100")
food("tea", "Tea with milk and sugar", "tea, chai, chaya, masala tea, ginger tea, milk tea, teneeru", "DRINK", "cup=150, small=100, glass=200", "milk 60, sugar 10, water 80", rank=1)
food("tea_no_sugar", "Tea with milk (no sugar)", "sugarless tea, tea without sugar, sugar free tea", "DRINK", "cup=150, small=100, glass=200", "milk 60, water 90")
food("black_tea", "Black or green tea", "green tea, black tea, lemon tea, sulaimani, kattan chaya, herbal tea", "DRINK", "cup=150", "tea 100")
food("milk", "Milk", "paal, whole milk, cow milk, full cream milk, palu, haalu, doodh, hot milk", "DRINK", "glass=200, cup=150", "milk 100", rank=1)
food("milk_toned", "Toned milk", "low fat milk, double toned milk, skimmed milk", "DRINK", "glass=200, cup=150", "milk_toned 100")
food("buttermilk", "Buttermilk", "mor, moru, majjiga, majjige, chaas, neer mor, sambaram, butter milk, masala mor", "DRINK", "glass=200", "curd 60, water 140", rank=1)
food("lassi", "Sweet lassi", "lassi, mango lassi", "DRINK", "glass=250", "curd 180, sugar 20, water 10")
food("badam_milk", "Badam milk", "badam paal, kesar badam milk, almond milk, masala milk", "DRINK", "glass=200", "milk 200, almond 10, sugar 15", 215)
food("rose_milk", "Rose milk", "flavoured milk, strawberry milk", "DRINK", "glass=250", "milk 200, sugar 20, water 5")
food("malt_drink", "Malted milk drink", "horlicks, boost, bournvita, complan, milo, health drink", "DRINK", "glass=200", "milk 180, malt 20")
food("milkshake", "Milkshake", "chocolate milkshake, banana milkshake, mango milkshake, vanilla milkshake, thick shake, cold coffee", "DRINK", "glass=300", "milk 200, ice_cream 50, sugar 15", est=True)
food("lime_juice", "Lime juice with sugar", "lemon juice, nimbu pani, lime soda, elumichai juice, lemonade, sarbath, nannari sarbath", "DRINK", "glass=250", "lemon_juice 15, sugar 15, water 220")
food("orange_juice", "Fresh orange juice", "mosambi juice, sathukudi juice, sweet lime juice, fruit juice, fresh juice, juice", "DRINK", "glass=250", "orange_juice 100")
food("sugarcane_juice", "Sugarcane juice", "karumbu juice, karumbu saaru, cheruku rasam, ganne ka ras", "DRINK", "glass=250", "sugarcane_juice 100", est=True)
food("tender_coconut", "Tender coconut water", "ilaneer, elaneer, coconut water, karikku, bondam, kobbari neellu", "DRINK", "piece=300, glass=250", "coconut_water 100")
food("cola", "Soft drink", "coke, pepsi, coca cola, thums up, soda, sprite, cool drink, cola, fanta, mirinda, seven up", "DRINK", "glass=250, can=330, bottle=600", "cola 100", est=True)
food("whey_protein", "Whey protein powder", "whey, protein powder, protein shake, protein scoop", "DRINK", "scoop=30", "whey 100", est=True)
food("beer", "Beer", "kingfisher, lager", "DRINK", "bottle=650, can=330, glass=300", "beer 100", est=True)
food("spirits", "Whisky, rum, vodka or brandy", "whisky, whiskey, rum, vodka, brandy, gin, liquor, peg", "DRINK", "small=30, large=60", "spirits 100", est=True)
food("wine", "Wine", "red wine, white wine", "DRINK", "glass=150", "wine 100", est=True)

# --- Fruit -------------------------------------------------------------------------------------
food("banana", "Banana", "vazhaipazham, pazham, poovan, robusta, yelakki, nendran pazham, arati pandu, balehannu, kela, rasthali", "FRUIT", "medium=100, small=60, large=130", "banana 100", rank=1)
food("apple", "Apple", "seb, apple fruit", "FRUIT", "medium=160, small=120", "apple 100")
food("orange", "Orange", "kamala orange, sathukudi, mosambi, sweet lime, santra, narinja, kamala pazham", "FRUIT", "medium=130", "orange 100")
food("mango", "Mango", "maambazham, mamidi pandu, aam, mavina hannu, banganapalli, alphonso, mampazham", "FRUIT", "medium=200, cup=165, slice=40", "mango 100")
food("papaya", "Papaya", "pappali, boppayi, papita, parangi pazham", "FRUIT", "cup=145, slice=100", "papaya 100")
food("guava", "Guava", "koyya, koyyapazham, jama, peru, amrood, seebe", "FRUIT", "medium=100", "guava 100")
food("grapes", "Grapes", "dhraksha, draksha, angoor, thirakshai", "FRUIT", "cup=150, handful=75", "grapes 100")
food("watermelon", "Watermelon", "tharpoosani, darbuja, tarbooz, kallangadi, thannimathan", "FRUIT", "cup=150, slice=280", "watermelon 100")
food("pomegranate", "Pomegranate", "mathulai, madhulai, danimma, anar, dalimbe", "FRUIT", "medium=150, cup=175", "pomegranate 100")
food("pineapple", "Pineapple", "annasi pazham, anasa, ananas", "FRUIT", "cup=165, slice=85", "pineapple 100")
food("sapota", "Sapota", "chikoo, chiku, sapotta", "FRUIT", "medium=80", "sapota 100")
food("jackfruit", "Jackfruit", "palapazham, pala pazham, panasa, chakka, halasina hannu", "FRUIT", "piece=30, cup=165", "jackfruit 100")
food("custard_apple", "Custard apple", "seetha pazham, sitaphal, sitaphalam", "FRUIT", "medium=120", "custard_apple 100")
food("muskmelon", "Muskmelon", "mulam pazham, kirni pazham, kharbuja, cantaloupe", "FRUIT", "cup=160", "muskmelon 100")
food("dates", "Dates", "pericham pazham, khajoor, kharjuram, dry dates", "FRUIT", "piece=8", "dates 100")
food("fruit_salad", "Fruit salad", "mixed fruits, cut fruits, fruit bowl, fruit chaat", "FRUIT", "cup=150, bowl=250", "banana 50, apple 50, papaya 50, grapes 30, pomegranate 20")

# --- Dairy -------------------------------------------------------------------------------------
food("curd", "Curd", "thayir, perugu, mosaru, dahi, yogurt, yoghurt, plain curd", "DAIRY", "cup=150, small cup=100, tbsp=15", "curd 100", rank=1)
food("greek_yogurt", "Greek yogurt", "hung curd, greek yoghurt, high protein yogurt", "DAIRY", "cup=150", "greek_yogurt 100")
food("paneer", "Paneer", "cottage cheese, panneer, raw paneer", "DAIRY", "serving=100, piece=20", "paneer 100", est=True)
food("tofu", "Tofu", "soya paneer, bean curd", "DAIRY", "serving=100", "tofu 100")
food("cheese", "Cheese", "cheese slice, cheese cube, processed cheese", "DAIRY", "slice=20, cube=25", "cheese 100", est=True)
food("ghee", "Ghee", "nei, neyyi, tuppa, clarified butter", "DAIRY", "tsp=5, tbsp=13", "ghee 100")
food("butter", "Butter", "vennai, venna, benne, makhan", "DAIRY", "tsp=5, tbsp=14", "butter 100")

# --- Nuts and seeds ----------------------------------------------------------------------------
food("peanuts", "Peanuts (roasted)", "groundnut, verkadalai, nilakadalai, palli, kadalekai, mungfali, kadalai, varutha kadalai", "NUTS", "handful=30, tbsp=10", "peanut_roasted 100")
food("cashews", "Cashew nuts", "mundhiri, munthiri paruppu, jeedi pappu, kaju, godambi, cashew", "NUTS", "handful=30, piece=1.6", "cashew 100")
food("almonds", "Almonds", "badam, almond", "NUTS", "handful=28, piece=1.2", "almond 100")
food("walnuts", "Walnuts", "akhrot, walnut", "NUTS", "handful=28, piece=4", "walnut 100")
food("pistachios", "Pistachios", "pista, pistachio", "NUTS", "handful=28", "pistachio 100")
food("roasted_gram", "Roasted gram", "pottukadalai, pori kadalai, putnalu, hurigadale, fried gram, chutney dal, bhuna chana, roasted chana", "NUTS", "handful=30, tbsp=10", "besan 100", est=True)
food("raisins", "Raisins", "kismis, dry grapes, ularntha dhraksha, kishmish", "NUTS", "tbsp=10, handful=30", "raisins 100")
food("peanut_butter", "Peanut butter", "groundnut butter", "NUTS", "tbsp=16", "peanut_butter 100")

# --- Chutneys and extras -----------------------------------------------------------------------
food("coconut_chutney", "Coconut chutney", "chutney, thengai chutney, kobbari pachadi, kayi chutney, white chutney", "EXTRA", DAB, "coconut 100, besan 25, oil 5, water 90", rank=1)
food("tomato_chutney", "Tomato chutney", "thakkali chutney, red chutney, onion chutney, vengaya chutney, kara chutney, tomato pachadi", "EXTRA", DAB, "tomato 300, onion 100, oil 20, urad 10", 300)
food("peanut_chutney", "Peanut chutney", "verkadalai chutney, palli chutney, groundnut chutney, shenga chutney", "EXTRA", DAB, "peanut 100, oil 5, tamarind 5, water 90")
food("green_chutney", "Green chutney", "pudina chutney, mint chutney, coriander chutney, kothamalli chutney, kothimeera pachadi", "EXTRA", DAB, "coriander 100, coconut 40, oil 5, besan 10, water 25")
food("idli_podi", "Idli podi", "milagai podi, gunpowder, podi, chutney powder, karam podi, molaga podi, paruppu podi", "EXTRA", "tsp=5, tbsp=12", "urad 50, chana 50, sesame 20, spice 10", 125)
food("pickle", "Pickle", "oorugai, urugai, achar, avakaya, uppinakayi, mango pickle, lemon pickle, thokku", "EXTRA", "tsp=7, tbsp=15", "mango 100, oil 30, spice 15", 150)
food("appalam", "Appalam (fried)", "papad, pappadam, appadam, happala, papadum, fried papad", "EXTRA", "piece=8", "urad 100, oil 25", 125)
food("papad_roasted", "Papad (roasted)", "roasted papad, sutta appalam, masala papad", "EXTRA", "piece=6", "urad 100", 100)
food("vathal", "Vathal (fried)", "vadam, vadagam, fryums, sandige, odiyalu, mor milagai, vathal", "EXTRA", "handful=15, piece=3", "rice_flour 100, oil 30", 125)
food("sugar", "Sugar", "sakkarai, chakkara, cheeni, white sugar", "EXTRA", "tsp=4, tbsp=12", "sugar 100")
food("jaggery", "Jaggery", "vellam, bellam, bella, gur, karupatti, nattu sakkarai, palm jaggery", "EXTRA", "piece=10, tsp=5, tbsp=15", "jaggery 100", est=True)
food("honey", "Honey", "then, thene, jenu tuppa, shahad", "EXTRA", "tsp=7, tbsp=21", "honey 100")
food("oil", "Cooking oil", "oil, sunflower oil, groundnut oil, gingelly oil, sesame oil, nallennai, coconut oil, olive oil, ennai", "EXTRA", "tsp=4.5, tbsp=13.5", "oil 100")
food("coconut", "Coconut (fresh)", "thengai, kobbari, tenginakayi, grated coconut, nariyal, coconut piece", "EXTRA", "tbsp=6, piece=20, cup=80", "coconut 100")
food("ketchup", "Tomato ketchup", "tomato sauce, sauce, ketchup", "EXTRA", "tbsp=15", "ketchup 100")
food("mayonnaise", "Mayonnaise", "mayo", "EXTRA", "tbsp=14", "mayo 100")
food("jam", "Jam", "fruit jam, mixed fruit jam", "EXTRA", "tbsp=20, tsp=7", "jam 100")

# --- Whole meals -------------------------------------------------------------------------------
food("veg_meals", "South Indian meals (veg)", "meals, full meals, veg meals, thali, sappadu, unlimited meals, lunch meals, bhojanam, oota, saapadu", "MEAL", "plate=1045", "@rice_cooked 400, @sambar 150, @rasam 120, @kootu 80, @beans_poriyal 80, curd 100, @appalam 8, @pickle 7, @payasam 60, @vatha_kuzhambu 40", est=True)
food("chicken_meals", "Chicken meals", "non veg meals, nonveg meals, chicken thali, kari sappadu", "MEAL", "plate=865", "@rice_cooked 400, @chicken_curry 150, @rasam 120, @beans_poriyal 80, curd 100, @appalam 8, @pickle 7", est=True)
food("fish_meals", "Fish meals", "meen sappadu, fish thali, fish curry meals", "MEAL", "plate=945", "@rice_cooked 400, @fish_curry 150, @fish_fry 80, @rasam 120, @beans_poriyal 80, curd 100, @appalam 8, @pickle 7", est=True)
food("idli_vada", "Idli vada", "idli vadai, idli vada combo, idli vada set", "MEAL", "plate=320", "@idli 80, @vada 45, @sambar 150, @coconut_chutney 45", est=True)
food("pongal_vada", "Pongal vada", "pongal vadai, pongal vada combo, ven pongal vada", "MEAL", "plate=440", "@pongal 200, @vada 45, @sambar 150, @coconut_chutney 45", est=True)
food("mini_tiffin", "Mini tiffin", "mini tiffin combo, tiffin combo", "MEAL", "plate=560", "@idli 80, @vada 45, @dosa 60, @pongal 100, @kesari 40, @sambar 150, @coconut_chutney 45, @tomato_chutney 40", est=True)


def load_usda(folder):
    names, values = {}, {}
    with open(os.path.join(folder, "food.csv"), newline="", encoding="utf-8") as handle:
        for row in csv.DictReader(handle):
            names[row["description"]] = row["fdc_id"]
    wanted = {"1008": 0, "1003": 1, "1005": 2, "1004": 3, "1079": 4}
    with open(os.path.join(folder, "food_nutrient.csv"), newline="", encoding="utf-8") as handle:
        for row in csv.DictReader(handle):
            slot = wanted.get(row["nutrient_id"])
            if slot is not None:
                values.setdefault(row["fdc_id"], [None] * 5)[slot] = float(row["amount"])
    return names, values


def resolve_ingredients(folder):
    names, values = load_usda(folder)
    table, problems = dict(APPROX), []
    for key, wanted in USDA.items():
        match = [wanted] if wanted in names else [name for name in names if name.startswith(wanted)]
        if len(match) != 1:
            problems.append(f"{key}: {wanted!r} matches {len(match)} foods {match[:5]}")
            continue
        row = values.get(names[match[0]])
        if row is None or any(value is None for value in row[:4]):
            problems.append(f"{key}: {match[0]!r} has no energy, protein, carbohydrate or fat value")
            continue
        table[key] = (row[0], row[1], row[2], row[3], row[4] or 0.0)
    if problems:
        sys.exit("Ingredients not found in the USDA table:\n  " + "\n  ".join(problems))
    return table


def parse_recipe(text):
    parts = []
    for item in text.split(","):
        key, grams = item.split()
        parts.append((key, float(grams)))
    return parts


def build(ingredients):
    by_id = {entry["id"]: entry for entry in FOODS}
    assert len(by_id) == len(FOODS), "two foods share an id"
    done = {}

    def per100(food_id, trail=()):
        if food_id in done:
            return done[food_id]
        assert food_id not in trail, f"recipes refer to each other in a circle: {trail + (food_id,)}"
        entry = by_id[food_id]
        totals, weight, used = [0.0] * 5, 0.0, set()
        for key, grams in parse_recipe(entry["recipe"]):
            if key.startswith("@"):
                values, inner = per100(key[1:], trail + (food_id,))
                used |= inner
            else:
                assert key in ingredients, f"{food_id}: unknown ingredient {key}"
                values = ingredients[key]
                used.add(key)
            for index in range(5):
                totals[index] += values[index] * grams / 100.0
            weight += grams
        makes = entry["makes"] or weight
        done[food_id] = ([value * 100.0 / makes for value in totals], used)
        return done[food_id]

    out = []
    for entry in FOODS:
        (kcal, protein, carbs, fat, fibre), used = per100(entry["id"])
        portions = []
        for item in entry["portions"].split(","):
            name, grams = item.split("=")
            portions.append([name.strip(), float(grams)])
        diet = "NON_VEGETARIAN" if used & MEAT else "EGGETARIAN" if used & EGG else "VEGETARIAN" if used & DAIRY else "VEGAN"
        single = len(parse_recipe(entry["recipe"])) == 1 and not entry["makes"] and not entry["recipe"].startswith("@")
        basis = "ESTIMATE" if entry["est"] else "MEASURED" if single and next(iter(used)) in USDA else "RECIPE"
        row = {
            "id": entry["id"],
            "name": entry["name"],
            "aka": ",".join(part.strip() for part in entry["aka"].split(",") if part.strip()),
            "cat": entry["cat"],
            "kcal": round(kcal, 1),
            "p": round(protein, 1),
            "c": round(carbs, 1),
            "f": round(fat, 1),
            "fib": round(fibre, 1),
            "portions": portions,
            "diet": diet,
            "basis": basis,
        }
        if entry["rank"]:
            row["rank"] = entry["rank"]
        out.append((row, used))
    return out


def check(rows):
    names = set()
    for row, used in rows:
        label = row["id"]
        assert row["name"].lower() not in names, f"{label}: the name is used twice"
        names.add(row["name"].lower())
        assert 0 < row["kcal"] <= 900, f"{label}: {row['kcal']} kcal per 100 g"
        assert row["portions"] and all(grams > 0 for _, grams in row["portions"]), f"{label}: bad portions"
        first = row["kcal"] * row["portions"][0][1] / 100.0
        assert 1 <= first <= 1300, f"{label}: one {row['portions'][0][0]} is {first:.0f} kcal"
        if not used & ALCOHOL and row["kcal"] > 15:
            # Fibre gives little energy, which is why the tolerance is wide for vegetables.
            from_macros = 4 * row["p"] + 4 * row["c"] + 9 * row["f"]
            assert abs(from_macros - row["kcal"]) <= max(12.0, row["kcal"] * 0.2), f"{label}: {row['kcal']} kcal but macros give {from_macros:.0f}"


def main():
    if len(sys.argv) != 2:
        sys.exit(__doc__)
    rows = build(resolve_ingredients(sys.argv[1]))
    check(rows)
    seed = {
        "version": SEED_VERSION,
        "source": "Ingredient values: U.S. Department of Agriculture, Agricultural Research Service. FoodData Central, SR Legacy (2018). "
        "Dishes are worked out from typical recipes and are estimates.",
        "foods": [row for row, _ in rows],
    }
    os.makedirs(os.path.dirname(OUTPUT), exist_ok=True)
    with open(OUTPUT, "w", encoding="utf-8") as handle:
        json.dump(seed, handle, ensure_ascii=False, separators=(",", ":"))
        handle.write("\n")
    for row, _ in rows:
        name, grams = row["portions"][0]
        print(f"{row['name'][:30]:30} {row['kcal']:6.0f}/100g  1 {name:10} {grams:5.0f} g = {row['kcal'] * grams / 100:5.0f} kcal  P {row['p'] * grams / 100:5.1f}  {row['basis'][:3]} {row['diet'][:5]}")
    print(f"{len(rows)} foods -> {os.path.normpath(OUTPUT)} ({os.path.getsize(OUTPUT) // 1024} KB)")


if __name__ == "__main__":
    main()
