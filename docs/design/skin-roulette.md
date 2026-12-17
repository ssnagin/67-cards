# Рулетка предметов с эффектами

## Поручение владельца

Нужна рулетка в духе открытия скинов Counter-Strike: лента с изображениями
предметов, каждый из которых соответствует положительному или отрицательному
игровому эффекту. Внешнее оформление должно напоминать рулетку скинов.

## Имеющаяся основа и открытые решения

Существующий `CASE` определяет сервером индивидуальные результаты игроков,
поддерживает вероятности и эффекты в баллах и процентах, фиксирует изменения и
показывает результаты ведущему, участникам и презентации. Обычная 3D-рулетка
используется для ставок на числа и цвета и имеет другую механику. По решению
владельца новое оформление заменяет прежнюю анимацию кейса и автоматически
использует готовые изображения предметов.

Компонент `SkinReel` отображает шесть встроенных изображений и эффекты секторов,
останавливается на уже определённом сервером результате за 4,2 секунды и
поддерживает уменьшение движения. Изображения распределяются по порядку
секторов циклически; нулевой вес исключает сектор из ленты. Игрок видит только
свой исход. У ведущего и на общем экране лента подписана именем первого игрока,
затем показываются результаты всех участников. Ведущий может продолжить после
остановки ленты. Результаты и баллы на сервере не менялись.

Файл шаблонов `frontend/app/assets/case/skins-sprite.png` создан встроенным
генератором изображений по запросу на сетку 3×2 с вымышленными игровыми
предметами без логотипов и текста. Это оформление не использует реальные
предметы Counter-Strike.

Промпт: «Create one 3 by 2 sprite sheet of six distinct fictional collectible game skin items for a Counter-Strike-inspired case-opening interface. Each cell equal-sized square with one isolated, polished stylized 3D game item centered and ample margins: a futuristic rifle skin, a decorative curved blade, a tactical glove, a pistol skin, a vibrant shield charm, and a metallic token. Individual items should be visually distinct in teal, gold, magenta, cobalt and red, on a consistent deep navy background, soft studio lighting, premium game inventory item render. Clean 3x2 arrangement with strictly straight grid, no frames, no text, no numbers, no logos, no recognizable branded items. Intended to be displayed as six independently cropped sprites.»

Визуальная проверка человеком не проводилась.
