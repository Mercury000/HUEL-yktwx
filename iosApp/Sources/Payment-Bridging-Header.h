#import <UIKit/UIKit.h>

NS_ASSUME_NONNULL_BEGIN
typedef void (^CXTResult)(NSString * _Nullable status);
void CXTPayAlipay(NSString *order, NSString *scheme, CXTResult completion);
void CXTHandleAlipay(NSURL *url, CXTResult completion);
BOOL CXTPayUnion(NSString *tn, NSString *scheme, UIViewController *controller);
void CXTHandleUnion(NSURL *url, CXTResult completion);
NS_ASSUME_NONNULL_END
