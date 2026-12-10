CREATE TEMP TABLE retired_items ON COMMIT DROP AS
SELECT i.id
FROM items i
JOIN item_types t ON t.id = i.type_id
WHERE t.key IN ('profile_background', 'statistic', 'perk');

UPDATE users u
SET item_essence = u.item_essence + held.amount,
    reserved_essence = u.reserved_essence - held.amount
FROM (
    SELECT current_bidder_id, SUM(current_bid) AS amount
    FROM market_listings
    WHERE status = 'active'
      AND current_bidder_id IS NOT NULL
      AND item_id IN (SELECT id FROM retired_items)
    GROUP BY current_bidder_id
) held
WHERE u.id = held.current_bidder_id;

DELETE FROM market_listings WHERE item_id IN (SELECT id FROM retired_items);
DELETE FROM user_crate_opens WHERE reward_item_id IN (SELECT id FROM retired_items);
DELETE FROM user_item_disintegrations WHERE item_id IN (SELECT id FROM retired_items);
DELETE FROM crate_contents WHERE reward_item_id IN (SELECT id FROM retired_items);
DELETE FROM milestone_items WHERE item_id IN (SELECT id FROM retired_items);
DELETE FROM milestone_set_items WHERE item_id IN (SELECT id FROM retired_items);
DELETE FROM campaign_difficulty_items WHERE item_id IN (SELECT id FROM retired_items);
DELETE FROM campaign_completion_items WHERE item_id IN (SELECT id FROM retired_items);
UPDATE level_thresholds SET awards_item_id = NULL WHERE awards_item_id IN (SELECT id FROM retired_items);
DELETE FROM user_item_links WHERE item_id IN (SELECT id FROM retired_items);
DELETE FROM items WHERE id IN (SELECT id FROM retired_items);
DELETE FROM item_types WHERE key IN ('profile_background', 'statistic', 'perk');

DELETE FROM user_settings
WHERE key IN ('equipped.profileBackground', 'equipped.profileBackgroundVariant',
              'equipped.statistic', 'equipped.statisticVariant');
